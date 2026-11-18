import { world, system, EquipmentSlot, EntityComponentTypes, ItemStack } from "@minecraft/server";

const SWAP_ITEM_ID = "swaphand:swap_button";
const COOLDOWN_TICKS = 5;
const GRANT_FLAG = "swaphand:received_item";

// Per-player bookkeeping, keyed by player id.
const lastRealSlot = new Map(); // hotbar slot to treat as "mainhand" when the button is used
const lastSeenSlot = new Map(); // selected slot index as of the previous tick
const lastUseTick = new Map(); // tick of the player's last successful swap

function getInventory(player) {
    return player.getComponent(EntityComponentTypes.Inventory)?.container;
}

function getEquippable(player) {
    return player.getComponent(EntityComponentTypes.Equippable);
}

// Give every player one swap button the first time they ever spawn, so the
// feature works out of the box. They can craft more if they lose it.
world.afterEvents.playerSpawn.subscribe(({ player, initialSpawn }) => {
    if (!initialSpawn) return;
    if (player.getDynamicProperty(GRANT_FLAG)) return;

    player.setDynamicProperty(GRANT_FLAG, true);
    getInventory(player)?.addItem(new ItemStack(SWAP_ITEM_ID, 1));
});

// Track which hotbar slot held the player's "real" item right before they
// switched onto the swap button, so pressing the button swaps the correct
// slot instead of swapping the button itself into the off-hand.
system.runInterval(() => {
    for (const player of world.getAllPlayers()) {
        const inventory = getInventory(player);
        if (!inventory) continue;

        const current = player.selectedSlotIndex;
        const previous = lastSeenSlot.get(player.id);

        if (previous !== current) {
            if (previous !== undefined) {
                const currentItem = inventory.getItem(current);
                const previousItem = inventory.getItem(previous);
                const switchedOntoButton = currentItem?.typeId === SWAP_ITEM_ID;
                const cameFromButton = previousItem?.typeId === SWAP_ITEM_ID;

                if (switchedOntoButton && !cameFromButton) {
                    lastRealSlot.set(player.id, previous);
                }
            }
            lastSeenSlot.set(player.id, current);
        }
    }
}, 1);

world.afterEvents.itemUse.subscribe((event) => {
    const { source: player, itemStack } = event;
    if (itemStack.typeId !== SWAP_ITEM_ID) return;

    const tick = system.currentTick;
    const last = lastUseTick.get(player.id) ?? -Infinity;
    if (tick - last < COOLDOWN_TICKS) return;

    const realSlot = lastRealSlot.get(player.id);
    if (realSlot === undefined) {
        player.onScreenDisplay.setActionBar("§cSelect the item you want to swap first, then tap the button again.");
        return;
    }

    const inventory = getInventory(player);
    const equippable = getEquippable(player);
    if (!inventory || !equippable) return;

    const mainItem = inventory.getItem(realSlot);
    const offhandItem = equippable.getEquipment(EquipmentSlot.Offhand);

    if (!mainItem && !offhandItem) {
        player.onScreenDisplay.setActionBar("§7Nothing to swap.");
        return;
    }

    equippable.setEquipment(EquipmentSlot.Offhand, mainItem);
    inventory.setItem(realSlot, offhandItem);
    player.selectedSlotIndex = realSlot;

    lastUseTick.set(player.id, tick);
    lastSeenSlot.set(player.id, realSlot);
    lastRealSlot.delete(player.id);

    player.playSound("random.pop", { pitch: 1.4 });
    player.onScreenDisplay.setActionBar("§aSwapped with off-hand.");
});

world.beforeEvents.playerLeave.subscribe(({ player }) => {
    lastRealSlot.delete(player.id);
    lastSeenSlot.delete(player.id);
    lastUseTick.delete(player.id);
});
