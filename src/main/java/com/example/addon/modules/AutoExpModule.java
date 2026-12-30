package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.player.SlotUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.component.type.AttributeModifierSlot;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;

public class AutoExpModule extends Module {
    private static final double REPAIR_START_PERCENT = 70.0;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> replenish = sgGeneral.add(new BoolSetting.Builder()
        .name("replenish")
        .description("Moves experience bottles from your inventory into the hotbar when needed.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> expSlot = sgGeneral.add(new IntSetting.Builder()
        .name("exp-slot")
        .description("Hotbar slot used for experience bottles when replenishing (1-9).")
        .defaultValue(6)
        .range(1, 9)
        .sliderRange(1, 9)
        .visible(replenish::get)
        .build()
    );

    private final Setting<Boolean> onlyGround = sgGeneral.add(new BoolSetting.Builder()
        .name("only-on-ground")
        .description("Only throw experience bottles while standing on the ground.")
        .defaultValue(false)
        .build()
    );

    private int repairingSlot = -1;

    public AutoExpModule() {
        super(AddonTemplate.CATEGORY, "auto-exp", "Repairs Mending armor with experience bottles.");
    }

    @Override
    public void onActivate() {
        repairingSlot = -1;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        if (onlyGround.get() && !mc.player.isOnGround()) return;

        if (repairingSlot == -1) {
            for (EquipmentSlot armorSlot : AttributeModifierSlot.ARMOR) {
                ItemStack armor = mc.player.getEquippedStack(armorSlot);
                if (shouldStartRepairing(armor)) {
                    repairingSlot = SlotUtils.ARMOR_START + armorSlot.getEntitySlotId();
                    break;
                }
            }
        }

        if (repairingSlot == -1) return;

        ItemStack armor = mc.player.getInventory().getStack(repairingSlot);
        if (!hasMending(armor) || armor.getDamage() <= 0) {
            repairingSlot = -1;
            return;
        }

        FindItemResult exp = InvUtils.find(Items.EXPERIENCE_BOTTLE);
        if (!exp.found()) return;

        if (!exp.isHotbar() && !exp.isOffhand()) {
            if (!replenish.get()) return;
            InvUtils.move().from(exp.slot()).toHotbar(expSlot.get() - 1);
        }

        Rotations.rotate(mc.player.getYaw(), 90, () -> {
            if (exp.getHand() != null) {
                mc.interactionManager.interactItem(mc.player, exp.getHand());
            } else {
                InvUtils.swap(exp.slot(), true);
                mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
                InvUtils.swapBack();
            }
        });
    }

    private boolean shouldStartRepairing(ItemStack stack) {
        if (!hasMending(stack)) return false;
        double remainingPercent = (stack.getMaxDamage() - stack.getDamage()) * 100.0 / stack.getMaxDamage();
        return remainingPercent <= REPAIR_START_PERCENT;
    }

    private boolean hasMending(ItemStack stack) {
        return !stack.isEmpty()
            && stack.getMaxDamage() > 0
            && Utils.hasEnchantments(stack, Enchantments.MENDING);
    }
}
