import { world, system, EquipmentSlot, EntityComponentTypes, ItemStack } from "@minecraft/server";

const SWAP_ITEM_ID = "swaphand:swap_button";
const COOLDOWN_TICKS = 5;
const GRANT_FLAG = "swaphand:received_item";

const lastSeenSlot = new Map(); // selected slot index as of the previous tick, per player id
const lastUseTick = new Map(); // tick of the player's last successful swap, per player id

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

function doSwap(player, inventory, equippable, realSlot) {
    const mainItem = inventory.getItem(realSlot);
    const offhandItem = equippable.getEquipment(EquipmentSlot.Offhand);

    if (!mainItem && !offhandItem) {
        player.selectedSlotIndex = realSlot;
        player.onScreenDisplay.setActionBar("§7Nothing to swap.");
        return;
    }

    equippable.setEquipment(EquipmentSlot.Offhand, mainItem);
    inventory.setItem(realSlot, offhandItem);
    player.selectedSlotIndex = realSlot;

    player.playSound("random.pop", { pitch: 1.4 });
    player.onScreenDisplay.setActionBar("§aSwapped with off-hand.");
}

// Tapping/selecting the button's hotbar slot (one tap on touch, or its number
// key) IS the button press: swap immediately, then snap the player straight
// back to the slot they were just on, so the button never stays "held".
system.runInterval(() => {
    for (const player of world.getAllPlayers()) {
        const inventory = getInventory(player);
        if (!inventory) continue;

        const current = player.selectedSlotIndex;
        const previous = lastSeenSlot.get(player.id);

        if (previous === current) continue;

        if (previous !== undefined) {
            const currentItem = inventory.getItem(current);
            const previousItem = inventory.getItem(previous);
            const switchedOntoButton = currentItem?.typeId === SWAP_ITEM_ID;
            const cameFromButton = previousItem?.typeId === SWAP_ITEM_ID;

            if (switchedOntoButton && !cameFromButton) {
                const tick = system.currentTick;
                const last = lastUseTick.get(player.id) ?? -Infinity;

                if (tick - last >= COOLDOWN_TICKS) {
                    const equippable = getEquippable(player);
                    if (equippable) {
                        doSwap(player, inventory, equippable, previous);
                        lastUseTick.set(player.id, tick);
                        lastSeenSlot.set(player.id, previous);
                        continue;
                    }
                }
            }
        }

        lastSeenSlot.set(player.id, current);
    }
}, 1);

world.beforeEvents.playerLeave.subscribe(({ player }) => {
    lastSeenSlot.delete(player.id);
    lastUseTick.delete(player.id);
});
