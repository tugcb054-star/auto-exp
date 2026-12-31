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

    private static final int SHOP_WAIT = 8;
    private static final int CONFIRM_WAIT = 4;
    private static final int PURCHASE_WAIT = 12;
    private static final int MAX_WAIT = 100;

    private enum Stage {
        IDLE,
        OPEN_SHOP,
        WAIT_GEAR,
        CLICK_TOTEM,
        WAIT_CONFIRM,
        CLICK_CONFIRM,
        WAIT_PURCHASE
    }

    private Stage stage = Stage.IDLE;
    private int ticks;
    private int totemsBeforePurchase;

    private static volatile boolean hideShopGui;

    public AutoShopModule() {
        super(
            AddonTemplate.CATEGORY,
            "auto-shop",
            "Automatically buys Totems when inventory has fewer than 10."
        );
    }

    public static boolean shouldHideShopGui() {
        return hideShopGui;
    }

    @Override
    public void onActivate() {
        reset();
        hideShopGui = true;
    }

    @Override
    public void onDeactivate() {
        hideShopGui = false;
        reset();
    }

    private void reset() {
        stage = Stage.IDLE;
        ticks = 0;
        totemsBeforePurchase = 0;
    }

    private void next(Stage next) {
        stage = next;
        ticks = 0;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null
            || mc.world == null
            || mc.getNetworkHandler() == null) {
            return;
        }

        ticks++;

        switch (stage) {
            case IDLE -> {
                if (countTotems() < REFILL_THRESHOLD) {
                    next(Stage.OPEN_SHOP);
                }
            }

            case OPEN_SHOP -> {
                mc.getNetworkHandler().sendChatCommand("shop open gear");
                next(Stage.WAIT_GEAR);
            }

            case WAIT_GEAR -> {
                if (hasServerMenu() && ticks >= SHOP_WAIT) {
                    next(Stage.CLICK_TOTEM);
                } else if (ticks > MAX_WAIT) {
                    next(Stage.IDLE);
                }
            }

            case CLICK_TOTEM -> {
                if (!hasServerMenu() || !clickSlot(TOTEM_SLOT)) {
                    next(Stage.IDLE);
                    return;
                }

                next(Stage.WAIT_CONFIRM);
            }

            case WAIT_CONFIRM -> {
                if (hasServerMenu() && ticks >= CONFIRM_WAIT) {
                    next(Stage.CLICK_CONFIRM);
                } else if (ticks > 60) {
                    next(Stage.IDLE);
                }
            }

            case CLICK_CONFIRM -> {
                if (!hasServerMenu()) {
                    next(Stage.IDLE);
                    return;
                }

                // Save count BEFORE clicking to detect successful purchase.
                totemsBeforePurchase = countTotems();

                if (!clickSlot(CONFIRM_SLOT)) {
                    next(Stage.IDLE);
                    return;
                }

                next(Stage.WAIT_PURCHASE);
            }

            case WAIT_PURCHASE -> {
                if (ticks < PURCHASE_WAIT) return;

                int currentTotems = countTotems();

                if (currentTotems > totemsBeforePurchase) {
                    if (isInventoryFull()) {
                        closeShopIfOpen();
                        next(Stage.IDLE);
                    } else {
                        // Continue buying until the inventory is full.
                        next(Stage.OPEN_SHOP);
                    }
                } else if (ticks > 80 || !hasServerMenu()) {
                    next(Stage.IDLE);
                }
            }
        }
    }

    private boolean hasServerMenu() {
        return mc.player != null
            && mc.player.currentScreenHandler
                != mc.player.playerScreenHandler;
    }

    private boolean clickSlot(int slot) {
        if (!hasServerMenu() || mc.interactionManager == null) {
            return false;
        }

        ScreenHandler handler = mc.player.currentScreenHandler;

        if (slot < 0 || slot >= handler.slots.size()) {
            return false;
        }

        mc.interactionManager.clickSlot(
            handler.syncId,
            slot,
            0,
            SlotActionType.PICKUP,
            mc.player
        );

        return true;
    }

    private int countTotems() {
        if (mc.player == null) return 0;

        int count = 0;

        for (int i = 0; i < mc.player.getInventory().size(); i++) {
            var stack = mc.player.getInventory().getStack(i);

            if (stack.isOf(Items.TOTEM_OF_UNDYING)) {
                count += stack.getCount();
            }
        }

        return count;
    }

    private boolean isInventoryFull() {
        return mc.player != null
            && mc.player.getInventory().getEmptySlot() == -1;
    }

    private void closeShopIfOpen() {
        if (hasServerMenu()) {
            mc.player.closeHandledScreen();
        }
    }
}
