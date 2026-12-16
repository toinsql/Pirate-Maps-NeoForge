package br.com.toin.piratemaps;

import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

final class ChartCaseMenu extends AbstractContainerMenu {
    static final int SIZE = 9;
    static final int OFFHAND = 40;
    private static final int INVENTORY_END = SIZE + 36;
    private final Inventory inventory;
    private final int heldSlot;
    private final ItemStack caseStack;

    ChartCaseMenu(int id, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(id, inventory, data.readVarInt(), ItemStack.EMPTY);
    }

    ChartCaseMenu(int id, Inventory inventory, int heldSlot, ItemStack caseStack) {
        super(PirateMaps.CASE_MENU.get(), id);
        this.inventory = inventory;
        this.heldSlot = heldSlot;
        this.caseStack = caseStack;
        var charts = new SimpleContainer(SIZE);
        if (!caseStack.isEmpty()) {
            var items = NonNullList.withSize(SIZE, ItemStack.EMPTY);
            caseStack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).copyInto(items);
            for (int slot = 0; slot < SIZE; slot++) charts.setItem(slot, items.get(slot));
            charts.addListener(container -> {
                for (int slot = 0; slot < SIZE; slot++) items.set(slot, container.getItem(slot));
                caseStack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
                inventory.setChanged();
            });
        }
        for (int slot = 0; slot < SIZE; slot++) {
            addSlot(new Slot(charts, slot, 8 + 18 * slot, 28) {
                @Override public boolean mayPlace(ItemStack stack) { return stack.is(PirateMaps.CHART.get()); }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addInventorySlot(9 + column + row * 9, 8 + 18 * column, 70 + 18 * row);
            }
        }
        for (int column = 0; column < 9; column++) addInventorySlot(column, 8 + 18 * column, 128);
    }

    private void addInventorySlot(int index, int x, int y) {
        addSlot(new Slot(inventory, index, x, y) {
            @Override public boolean mayPlace(ItemStack stack) { return index != heldSlot; }
            @Override public boolean mayPickup(Player player) { return index != heldSlot; }
        });
    }

    @Override
    public boolean stillValid(Player player) {
        return caseStack.isEmpty() ? player.level().isClientSide()
                : caseStack.is(PirateMaps.CHART_CASE.get()) && inventory.getItem(heldSlot) == caseStack && !player.isSpectator();
    }

    @Override
    public void clicked(int slot, int button, ClickType click, Player player) {
        if (!stillValid(player) || (click == ClickType.SWAP && button == heldSlot)) return;
        super.clicked(slot, button, click, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!stillValid(player) || index < 0 || index >= INVENTORY_END) return ItemStack.EMPTY;
        var slot = slots.get(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        var stack = slot.getItem();
        var original = stack.copy();
        if (index < SIZE) {
            if (!moveItemStackTo(stack, SIZE, INVENTORY_END, true)) return ItemStack.EMPTY;
        } else if (!stack.is(PirateMaps.CHART.get()) || !moveItemStackTo(stack, 0, SIZE, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player, stack);
        return original;
    }
}
