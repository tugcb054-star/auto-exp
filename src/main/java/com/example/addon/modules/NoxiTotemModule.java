// Chuyển thể từ AutoTotem của Noxilon (GPL-3.0; tác giả: thonsanlo, HumanBeing, EU)
package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;

public class NoxiTotemModule extends Module {
    public enum Mode { Totem, Crystal, Gapple }

    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Mode> item = sg.add(new EnumSetting.Builder<Mode>()
        .name("item").description("Món để ở tay phụ khi an toàn.").defaultValue(Mode.Totem).build());
    private final Setting<Integer> health = sg.add(new IntSetting.Builder()
        .name("health").description("Máu từ mức này trở xuống thì cầm totem.")
        .defaultValue(16).range(0, 36).sliderRange(0, 36).build());
    private final Setting<Integer> fallDistance = sg.add(new IntSetting.Builder()
        .name("fall-distance").defaultValue(20).range(0, 80).sliderRange(0, 80).build());
    private final Setting<Boolean> elytraCheck = bool("elytra-check", true);
    private final Setting<Boolean> useGapple = bool("use-gapple", true);
    private final Setting<Boolean> sword = bool("sword", true);
    private final Setting<Boolean> pickaxe = bool("pickaxe", true);
    private final Setting<Boolean> holdingTotem = bool("totem", false);
    private final Setting<Boolean> lethalOverride = bool("lethal-override", false);
    private final Setting<Boolean> noTotemGap = bool("no-totem-gap", false);
    private final Setting<Boolean> swapAction = bool("1.17+", true);
    private final Setting<Boolean> smartMine = bool("smart-mine", false);
    private final Setting<Boolean> antiMace = bool("anti-mace", false);
    private final Setting<Integer> maceRange = sg.add(new IntSetting.Builder()
        .name("mace-range").defaultValue(12).range(0, 24).sliderRange(0, 24)
        .visible(antiMace::get).build());

    public NoxiTotemModule() {
        super(AddonTemplate.CATEGORY, "noxi-totem", "Auto totem theo Noxilon. Hãy tắt auto-totem của Meteor.");
    }

    private Setting<Boolean> bool(String name, boolean value) {
        return sg.add(new BoolSetting.Builder().name(name).defaultValue(value).build());
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (!mc.player.isAlive()) return;

        ScreenHandler handler = mc.player.currentScreenHandler;
        boolean inventory = mc.currentScreen instanceof InventoryScreen;
        ItemStack cursor = handler.getCursorStack();
        if (mc.currentScreen instanceof HandledScreen<?> && !cursor.isEmpty()) return;

        Item target = choose();

        // Dọn món đang kẹt trên con trỏ
        if (!cursor.isEmpty()) {
            if (cursor.isOf(target)) click(handler, SlotUtils.indexToId(SlotUtils.OFFHAND), 0, SlotActionType.PICKUP);
            if (!inventory && !handler.getCursorStack().isEmpty()) stashCursor(handler);
            return;
        }

        if (mc.player.getOffHandStack().isOf(target)) return;
        int slot = find(target);
        if (slot == -1) return;

        if (mc.player.isUsingItem()) mc.interactionManager.stopUsingItem(mc.player);

        if (swapAction.get()) click(handler, SlotUtils.indexToId(slot), 40, SlotActionType.SWAP);
        else InvUtils.move().from(slot).toOffhand();
    }

    private Item choose() {
        boolean totem = has(Items.TOTEM_OF_UNDYING);
        Item gap = has(Items.ENCHANTED_GOLDEN_APPLE) ? Items.ENCHANTED_GOLDEN_APPLE
            : has(Items.GOLDEN_APPLE) ? Items.GOLDEN_APPLE : null;

        ItemStack main = mc.player.getMainHandStack();
        boolean gapHand = (sword.get() && (main.isIn(ItemTags.SWORDS) || main.isIn(ItemTags.AXES)))
            || (pickaxe.get() && main.isIn(ItemTags.PICKAXES))
            || (holdingTotem.get() && main.isOf(Items.TOTEM_OF_UNDYING));

        // Giữ chuột phải để ăn táo
        if (useGapple.get() && mc.options.useKey.isPressed() && gapHand && gap != null
            && (lethalOverride.get() || !danger() || !totem)) return gap;

        if (danger()) {
            if (totem) return Items.TOTEM_OF_UNDYING;
            if (noTotemGap.get() && gap != null) return gap;
        }

        if (totem && item.get() == Mode.Crystal && smartMine.get() && !mc.interactionManager.isBreakingBlock()) {
            return Items.TOTEM_OF_UNDYING;
        }

        if (item.get() == Mode.Crystal && has(Items.END_CRYSTAL)) return Items.END_CRYSTAL;
        if (item.get() == Mode.Gapple && gap != null) return gap;
        if (totem) return Items.TOTEM_OF_UNDYING;
        if (noTotemGap.get() && gap != null) return gap;
        return mc.player.getOffHandStack().getItem();
    }

    private boolean danger() {
        if (mc.player.getHealth() + mc.player.getAbsorptionAmount() <= health.get()) return true;
        if (mc.player.fallDistance > fallDistance.get()) return true;
        if (elytraCheck.get() && mc.player.getEquippedStack(EquipmentSlot.CHEST).isOf(Items.ELYTRA)) return true;
        if (!antiMace.get()) return false;

        double range = maceRange.get() * maceRange.get();
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p != mc.player && !Friends.get().isFriend(p)
                && mc.player.squaredDistanceTo(p) <= range
                && p.fallDistance >= 1.5 && p.getMainHandStack().isOf(Items.MACE)) return true;
        }
        return false;
    }

    private int find(Item target) {
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getStack(i).isOf(target)) return i;
        }
        return -1;
    }

    private boolean has(Item target) {
        return find(target) != -1 || mc.player.getOffHandStack().isOf(target)
            || mc.player.currentScreenHandler.getCursorStack().isOf(target);
    }

    private void stashCursor(ScreenHandler handler) {
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getStack(i).isEmpty()) {
                click(handler, SlotUtils.indexToId(i), 0, SlotActionType.PICKUP);
                return;
            }
        }
    }

    private void click(ScreenHandler handler, int slot, int button, SlotActionType type) {
        mc.interactionManager.clickSlot(handler.syncId, slot, button, type, mc.player);
    }
}
