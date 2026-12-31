// Chuyển thể từ KingMCTotem của Noxilon (GPL-3.0; tác giả: thonsanlo, HumanBeing, EU)
package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.screen.slot.SlotActionType;

import java.util.List;
import java.util.stream.IntStream;

public class KingTotemModule extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Boolean> dropNonTotems = bool("drop-non-totems", "Vứt đồ khác khỏi ô totem.");
    private final Setting<Boolean> refill = bool("refill-from-inventory", "Chuyển totem từ túi vào ô trống.");
    private final Setting<Boolean> lockHotbar = bool("lock-hotbar", "Chỉ cho chọn các ô totem.");
    private final Setting<Integer> popsToBuy = number("pops-to-buy", 2, 1, 36);
    private final Setting<Integer> totemAmount = number("totem-amount", 4, 1, 9);
    private final Setting<Integer> slot1 = number("slot-1", 5, 1, 9);
    private final Setting<Integer> slot2 = number("slot-2", 6, 0, 9);
    private final Setting<Integer> slot3 = number("slot-3", 7, 0, 9);
    private final Setting<Integer> slot4 = number("slot-4", 8, 0, 9);

    private int pops;
    private long popTime;

    public KingTotemModule() {
        super(AddonTemplate.CATEGORY, "king-totem", "Giữ totem trên hotbar và mua bù qua auto-shop.");
    }

    private Setting<Boolean> bool(String name, String description) {
        return sg.add(new BoolSetting.Builder().name(name).description(description).defaultValue(false).build());
    }

    private Setting<Integer> number(String name, int value, int min, int max) {
        return sg.add(new IntSetting.Builder().name(name).defaultValue(value).range(min, max).sliderRange(min, max).build());
    }

    @Override
    public void onActivate() {
        pops = 0;
        popTime = 0;
    }

    @EventHandler
    private void onPacket(PacketEvent.Receive event) {
        if (!(event.packet instanceof EntityStatusS2CPacket packet) || packet.getStatus() != 35) return;
        mc.execute(() -> {
            if (mc.world == null || packet.getEntity(mc.world) != mc.player) return;
            if (mc.player.getMainHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
                popTime = System.currentTimeMillis();
                pops++;
            }
        });
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (!mc.player.isAlive()) {
            pops = 0;
            return;
        }

        List<Integer> slots = slots();
        afterPop();
        if (lockHotbar.get() && !mc.options.useKey.isPressed() && !mc.player.isUsingItem()) keepTotemSelected(slots);

        AutoShopModule shop = Modules.get().get(AutoShopModule.class);
        boolean inOwnInventory = mc.player.currentScreenHandler == mc.player.playerScreenHandler;
        if (inOwnInventory && mc.player.currentScreenHandler.getCursorStack().isEmpty() && !shop.inHubOrLogin()) {
            fixSlots(slots);
        }

        int have = (int) IntStream.range(0, 9).filter(this::isTotem).count();
        if (have >= Math.max(slots.size(), totemAmount.get())) {
            pops = 0;
        } else if (pops >= popsToBuy.get() && shop.isActive()
            && IntStream.range(0, 9).anyMatch(i -> stack(i).isEmpty())) {
            shop.buyTotemNow(Math.max(1, totemAmount.get() - have));
        }
    }

    private List<Integer> slots() {
        return IntStream.of(slot1.get(), slot2.get(), slot3.get(), slot4.get())
            .filter(s -> s > 0).map(s -> s - 1).distinct().sorted().boxed().toList();
    }

    // Vừa nổ totem tay chính thì chuyển sang totem khác trên hotbar (trong 3 giây)
    private void afterPop() {
        if (popTime == 0) return;
        if (System.currentTimeMillis() - popTime > 3000) {
            popTime = 0;
            return;
        }
        ItemStack held = mc.player.getMainHandStack();
        if (!held.isEmpty()) {
            if (!held.isOf(Items.TOTEM_OF_UNDYING)) popTime = 0;
            return;
        }
        for (int i = 0; i < 9; i++) {
            if (!isTotem(i)) continue;
            InvUtils.swap(i, false);
            popTime = 0;
            return;
        }
    }

    private void keepTotemSelected(List<Integer> slots) {
        int selected = mc.player.getInventory().getSelectedSlot();
        if (slots.contains(selected) && isTotem(selected)) return;
        for (int s : slots) {
            if (isTotem(s)) {
                InvUtils.swap(s, false);
                return;
            }
        }
        if (!isTotem(selected) && !slots.contains(selected)) InvUtils.swap(slots.get(0), false);
    }

    private void fixSlots(List<Integer> slots) {
        if (mc.player.isCreative() || mc.player.isSpectator()) return;
        int syncId = mc.player.currentScreenHandler.syncId;

        for (int s : slots) {
            if (dropNonTotems.get() && !stack(s).isEmpty() && !isTotem(s)) {
                mc.interactionManager.clickSlot(syncId, 36 + s, 1, SlotActionType.THROW, mc.player);
                return;
            }
        }
        if (!refill.get()) return;
        for (int s : slots) {
            if (!stack(s).isEmpty()) continue;
            for (int i = 9; i < 36; i++) {
                if (!isTotem(i)) continue;
                mc.interactionManager.clickSlot(syncId, i, s, SlotActionType.SWAP, mc.player);
                return;
            }
        }
    }

    private ItemStack stack(int slot) {
        return mc.player.getInventory().getStack(slot);
    }

    private boolean isTotem(int slot) {
        return stack(slot).isOf(Items.TOTEM_OF_UNDYING);
    }
}
