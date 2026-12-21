package dev.adaptiveres.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkQueryPoolCreateInfo;
import org.lwjgl.vulkan.VkQueueFamilyProperties;

import java.nio.IntBuffer;
import java.nio.LongBuffer;

import static org.lwjgl.vulkan.VK10.*;

/**
 * Measures GPU frame time with a Vulkan timestamp query pool.
 *
 * <p>Two timestamps bracket each frame's GPU work: {@code TOP_OF_PIPE} when the frame's commands start and
 * {@code BOTTOM_OF_PIPE} once all of them have finished. The difference in ticks is converted to
 * nanoseconds with {@code VkPhysicalDeviceLimits::timestampPeriod} and masked to the queue family's
 * {@code timestampValidBits}. Results are read back a few frames later without waiting
 * ({@code VK_QUERY_RESULT_WITH_AVAILABILITY_BIT}), so measuring never stalls the CPU.</p>
 *
 * <p>Each slot is reset with {@code vkCmdResetQueryPool} right before it is written, and additionally
 * from the host ({@code vkResetQueryPool}, core in Vulkan 1.2; Minecraft's backend enables
 * {@code hostQueryReset} and uses it itself) right after its results were read. The host reset means a
 * slot can never report stale values from its previous use before the GPU has rewritten it.</p>
 */
public final class VkGpuTimer {
    /** Frames that may be in flight before we read their timestamps back. */
    private static final int SLOTS = 6;

    private final VkDevice device;
    private final long queryPool;
    private final double nanosPerTick;
    private final long validMask;
    /** Frame number that owns each slot, or -1 if the slot is free (reset and unused). */
    private final long[] slotFrame = new long[SLOTS];
    /** How many of the slot's two queries were written (1 = frame abandoned before {@link #end}). */
    private final int[] slotWritten = new int[SLOTS];
    private long frameCounter;
    private int activeSlot = -1;
    private double lastGpuMs = Double.NaN;
    private boolean fresh;
    private boolean destroyed;

    private VkGpuTimer(VkDevice device, long queryPool, double nanosPerTick, long validMask) {
        this.device = device;
        this.queryPool = queryPool;
        this.nanosPerTick = nanosPerTick;
        this.validMask = validMask;
        java.util.Arrays.fill(slotFrame, -1);
    }

    /** Creates a timer, or returns null if the device cannot do timestamp queries on its graphics queue. */
    public static VkGpuTimer create(VkDevice device) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.calloc(stack);
            vkGetPhysicalDeviceProperties(device.getPhysicalDevice(), props);
            float period = props.limits().timestampPeriod();
            if (!(period > 0)) {
                return null;
            }

            IntBuffer count = stack.mallocInt(1);
            vkGetPhysicalDeviceQueueFamilyProperties(device.getPhysicalDevice(), count, null);
            VkQueueFamilyProperties.Buffer families = VkQueueFamilyProperties.calloc(count.get(0), stack);
            vkGetPhysicalDeviceQueueFamilyProperties(device.getPhysicalDevice(), count, families);
            int validBits = 0;
            for (int i = 0; i < families.capacity(); i++) {
                VkQueueFamilyProperties family = families.get(i);
                if ((family.queueFlags() & VK_QUEUE_GRAPHICS_BIT) != 0) {
                    validBits = family.timestampValidBits();
                    break;
                }
            }
            if (validBits == 0) {
                return null;
            }

            VkQueryPoolCreateInfo info = VkQueryPoolCreateInfo.calloc(stack)
                    .sType$Default()
                    .queryType(VK_QUERY_TYPE_TIMESTAMP)
                    .queryCount(SLOTS * 2);
            LongBuffer pool = stack.mallocLong(1);
            if (vkCreateQueryPool(device, info, null, pool) != VK_SUCCESS) {
                return null;
            }
            VK12.vkResetQueryPool(device, pool.get(0), 0, SLOTS * 2);
            long mask = validBits >= 64 ? -1L : (1L << validBits) - 1;
            return new VkGpuTimer(device, pool.get(0), period, mask);
        }
    }

    /** Records the start timestamp into the frame's command buffer (must be outside a render pass). */
    public void begin(VkCommandBuffer cmd) {
        if (destroyed) {
            return;
        }
        if (activeSlot >= 0) {
            // The previous frame never reached end(): let poll() recycle its half-written slot.
            slotFrame[activeSlot] = frameCounter++;
            slotWritten[activeSlot] = 1;
            activeSlot = -1;
        }
        poll();
        int slot = (int) (frameCounter % SLOTS);
        if (slotFrame[slot] >= 0) {
            // Still waiting for this slot's results: the GPU is many frames behind. Skip measuring this frame.
            frameCounter++;
            return;
        }
        // Reset in the command buffer as well: the spec (and the validation layer) want every query reset
        // on the device timeline before it is written. The host reset in poll() additionally makes the
        // slot read as "unavailable" right away, so stale results can never be picked up.
        vkCmdResetQueryPool(cmd, queryPool, slot * 2, 2);
        vkCmdWriteTimestamp(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, queryPool, slot * 2);
        activeSlot = slot;
    }

    /** Records the end timestamp. */
    public void end(VkCommandBuffer cmd) {
        if (destroyed || activeSlot < 0) {
            return;
        }
        vkCmdWriteTimestamp(cmd, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, queryPool, activeSlot * 2 + 1);
        slotFrame[activeSlot] = frameCounter++;
        slotWritten[activeSlot] = 2;
        activeSlot = -1;
    }

    /** Collects every finished measurement without blocking; keeps the newest one. */
    public void poll() {
        if (destroyed) {
            return;
        }
        long newestFrame = -1;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer data = stack.mallocLong(4); // [start, startAvailable, end, endAvailable]
            for (int slot = 0; slot < SLOTS; slot++) {
                if (slotFrame[slot] < 0) {
                    continue;
                }
                int written = slotWritten[slot];
                int result = vkGetQueryPoolResults(device, queryPool, slot * 2, written, data, 16,
                        VK_QUERY_RESULT_64_BIT | VK_QUERY_RESULT_WITH_AVAILABILITY_BIT);
                if (result != VK_SUCCESS && result != VK_NOT_READY) {
                    continue; // device lost or similar; the game will report it
                }
                boolean startReady = data.get(1) != 0;
                boolean endReady = written == 2 && data.get(3) != 0;
                if (written == 2 && endReady && startReady) {
                    long ticks = (data.get(2) - data.get(0)) & validMask;
                    if (slotFrame[slot] > newestFrame) {
                        newestFrame = slotFrame[slot];
                        lastGpuMs = ticks * nanosPerTick / 1_000_000.0;
                        fresh = true;
                    }
                } else if (!(written == 1 && startReady)) {
                    continue; // not finished on the GPU yet
                }
                // GPU is done with both queries: reset on the host so the slot is clean for reuse.
                VK12.vkResetQueryPool(device, queryPool, slot * 2, 2);
                slotFrame[slot] = -1;
                slotWritten[slot] = 0;
            }
        }
    }

    /** GPU time of the most recently completed frame in ms, NaN until the first result arrives. */
    public double lastGpuMs() {
        return lastGpuMs;
    }

    /** The newest GPU time if it has not been returned before, otherwise NaN (so averages are not skewed). */
    public double takeFreshGpuMs() {
        if (!fresh) {
            return Double.NaN;
        }
        fresh = false;
        return lastGpuMs;
    }

    public void destroy() {
        if (!destroyed) {
            destroyed = true;
            VK10.vkDestroyQueryPool(device, queryPool, null);
        }
    }
}
