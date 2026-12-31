package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;

public class AutoShopModule extends Module {
    // These slot numbers are based on the menu positions previously discussed.
    // They must be verified against the server's actual ScreenHandler slot IDs.
    private static final int TOTEM_SLOT = 13;
    private static final int CONFIRM_SLOT = 24;

    private enum Stage {
        OPEN_SHOP, WAIT_GEAR, CLICK_TOTEM, WAIT_CONFIRM, CLICK_CONFIRM, WAIT_GEAR_AGAIN
    }

    private Stage stage;
    private int ticks;
    private int previousSyncId;

    public AutoShopModule() {
        super(AddonTemplate.CATEGORY, "auto-shop", "Buys Totems from /shop open gear.");
    }

    @Override
    public void onActivate() {
        stage = Stage.OPEN_SHOP;
        ticks = 0;
        previousSyncId = -1;
        setHideShopGui(true);
    }

    @Override
    public void onDeactivate() {
        setHideShopGui(false);
        stage = null;
        ticks = 0;
    }

    public static boolean shouldHideShopGui() {
        return hideShopGui;
    }

    private static volatile boolean hideShopGui;

    private static void setHideShopGui(boolean value) {
        hideShopGui = value;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.getNetworkHandler() == null) {
            toggle();
            return;
        }

        ticks++;

        switch (stage) {
            case OPEN_SHOP -> {
                mc.getNetworkHandler().sendChatCommand("shop open gear");
                stage = Stage.WAIT_GEAR;
                ticks = 0;
            }

            case WAIT_GEAR -> {
                if (hasServerMenu() && ticks >= 8) {
                    previousSyncId = mc.player.currentScreenHandler.syncId;
                    stage = Stage.CLICK_TOTEM;
                    ticks = 0;
                } else if (ticks > 100) {
                    toggle();
                }
            }

            case CLICK_TOTEM -> {
                if (!hasServerMenu()) {
                    toggle();
                    return;
                }
                clickSlot(TOTEM_SLOT);
                previousSyncId = mc.player.currentScreenHandler.syncId;
                stage = Stage.WAIT_CONFIRM;
                ticks = 0;
            }

            case WAIT_CONFIRM -> {
                if (hasServerMenu()
                    && mc.player.currentScreenHandler.syncId != previousSyncId
                    && ticks >= 2) {
                    stage = Stage.CLICK_CONFIRM;
                    ticks = 0;
                } else if (ticks > 60) {
                    toggle();
                }
            }

            case CLICK_CONFIRM -> {
                if (!hasServerMenu()) {
                    toggle();
                    return;
                }
                clickSlot(CONFIRM_SLOT);
                previousSyncId = mc.player.currentScreenHandler.syncId;
                stage = Stage.WAIT_GEAR_AGAIN;
                ticks = 0;
            }

            case WAIT_GEAR_AGAIN -> {
                if (isInventoryFull()) {
                    mc.player.closeHandledScreen();
                    toggle();
                    return;
                }

                if (hasServerMenu()
                    && mc.player.currentScreenHandler.syncId != previousSyncId
                    && ticks >= 3) {
                    stage = Stage.CLICK_TOTEM;
                    ticks = 0;
                } else if (ticks > 80) {
                    // Stop rather than repeatedly clicking an unknown menu.
                    toggle();
                }
            }
        }
    }

    private boolean hasServerMenu() {
        return mc.player != null
            && mc.player.currentScreenHandler != mc.player.playerScreenHandler;
    }

    private void clickSlot(int slot) {
        ScreenHandler handler = mc.player.currentScreenHandler;
        mc.interactionManager.clickSlot(
            handler.syncId,
            slot,
            0,
            SlotActionType.PICKUP,
            mc.player
        );
    }

    private boolean isInventoryFull() {
        return mc.player.getInventory().getEmptySlot() == -1;
    }
}
