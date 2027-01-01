package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;

public class PearlPhaseModule extends Module {
    private final Setting<Integer> pitch = settings.getDefaultGroup().add(new IntSetting.Builder()
        .name("pitch").description("Góc cúi khi ném ngọc.")
        .defaultValue(80).range(60, 89).sliderRange(60, 89).build());

    public PearlPhaseModule() {
        super(AddonTemplate.CATEGORY, "pearl-phase", "Ném ngọc ender để chui vào block trước mặt.");
    }

    @Override
    public void onActivate() {
        if (mc.player == null || mc.interactionManager == null) {
            toggle();
            return;
        }

        FindItemResult pearl = InvUtils.findInHotbar(Items.ENDER_PEARL);
        if (!pearl.found()) {
            warning("Không có ngọc ender trên hotbar.");
            toggle();
            return;
        }

        Rotations.rotate(mc.player.getYaw(), pitch.get(), () -> {
            InvUtils.swap(pearl.slot(), true);
            mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
            InvUtils.swapBack();
        });
        toggle();
    }
}
