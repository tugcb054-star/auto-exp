package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;

public class AutoShopModule extends Module {
    private static final int TOTEM_SLOT = 13;
    private static final int CONFIRM_SLOT = 24;
    private static final int REFILL_THRESHOLD = 10;

    private enum Stage {
        IDLE, OPEN_SHOP, WAIT_GEAR, CLICK_TOTEM, WAIT_CONFIRM,
        CLICK_CONFIRM, WAIT_AFTER_PURCHASE
    }

    private Stage stage = Stage.IDLE;
    private int ticks;
    private int totemsBeforePurchase;

    public AutoShopModule() {
        super(AddonTemplate.CATEGORY, "auto-shop",
            "Automatically refills Totems when fewer than 10 remain.");
    }

    @Override
    public void onActivate() {
        stage = Stage.IDLE;
        ticks = 0;
        setHideShopGui(true);
    }

    @Override
    public void onDeactivate() {
        setHideShopGui(false);
        stage = Stage.IDLE;
        ticks = 0;
    }

    private static volatile boolean hideShopGui;

    public static boolean shouldHideShopGui() {
        return hideShopGui;
    }

    private static void setHideShopGui(boolean value) {
        hideShopGui = value;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) {
            return;
        }

        ticks++;

        switch (stage) {
            case IDLE -> {
                if (countTotems() < REFILL_THRESHOLD) {
                    stage = Stage.OPEN_SHOP;
                    ticks = 0;
                }
            }

            case OPEN_SHOP -> {
                mc.getNetworkHandler().sendChatCommand("shop open gear");
                stage = Stage.WAIT_GEAR;
                ticks = 0;
            }

            case WAIT_GEAR -> {
                if (hasServerMenu() && ticks >= 8) {
                    stage = Stage.CLICK_TOTEM;
                    ticks = 0;
                } else if (ticks > 100) {
                    returnToIdle();
                }
            }

            case CLICK_TOTEM -> {
                if (!hasServerMenu() || !clickSlot(TOTEM_SLOT)) {
                    returnToIdle();
                    return;
                }
                stage = Stage.WAIT_CONFIRM;
                ticks = 0;
            }

            case WAIT_CONFIRM -> {
                // The server may update the same ScreenHandler without changing syncId.
                if (hasServerMenu() && ticks >= 4) {
                    stage = Stage.CLICK_CONFIRM;
                    ticks = 0;
                } else if (ticks > 60) {
                    returnToIdle();
                }
            }

            case CLICK_CONFIRM -> {
                if (!hasServerMenu() || !clickSlot(CONFIRM_SLOT)) {
                    returnToIdle();
                    return;
                }
                totemsBeforePurchase = countTotems();
                stage = Stage.WAIT_AFTER_PURCHASE;
                ticks = 0;
            }

            case WAIT_AFTER_PURCHASE -> {
                if (ticks >= 12) {
                    int currentTotems = countTotems();

                    if (isInventoryFull()) {
                        closeShopIfOpen();
                        returnToIdle();
                    } else if (currentTotems > totemsBeforePurchase) {
                        // Reopen Gear for the next purchase cycle; module stays enabled.
                        stage = Stage.OPEN_SHOP;
                        ticks = 0;
                    } else if (ticks > 80 || !hasServerMenu()) {
                        // Avoid repeatedly clicking if the server rejected the purchase.
                        returnToIdle();
                    }
                }
            }
        }
    }

    private boolean hasServerMenu() {
        return mc.player != null
            && mc.player.currentScreenHandler != mc.player.playerScreenHandler;
    }

    private boolean clickSlot(int slot) {
        if (!hasServerMenu() || mc.interactionManager == null) return false;

        ScreenHandler handler = mc.player.currentScreenHandler;
        if (slot < 0 || slot >= handler.slots.size()) return false;

        mc.interactionManager.clickSlot(
            handler.syncId, slot, 0, SlotActionType.PICKUP, mc.player
        );
        return true;
    }

    private int countTotems() {
        int count = 0;
        for (int i = 0; i < mc.player.getInventory().size(); i++) {
            var stack = mc.player.getInventory().getStack(i);
            if (stack.isOf(Items.TOTEM_OF_UNDYING)) count += stack.getCount();
        }
        return count;
    }

    private boolean isInventoryFull() {
        return mc.player.getInventory().getEmptySlot() == -1;
    }

    private void closeShopIfOpen() {
        if (hasServerMenu()) mc.player.closeHandledScreen();
    }

    private void returnToIdle() {
        stage = Stage.IDLE;
        ticks = 0;
    }
}
