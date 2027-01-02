package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

public class ClickMineModule extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Double> range = sg.add(new DoubleSetting.Builder()
        .name("range").defaultValue(5).range(1, 6).sliderRange(1, 6).build());
    private final Setting<Boolean> remine = sg.add(new BoolSetting.Builder()
        .name("remine").description("Block bị đặt lại thì đào tiếp.").defaultValue(true).build());

    private BlockPos pos;
    private Direction side;
    private double progress;
    private int wait;

    public ClickMineModule() {
        super(AddonTemplate.CATEGORY, "click-mine", "Bấm một lần, block tự vỡ.");
    }

    @Override
    public void onActivate() {
        pos = null;
    }

    @EventHandler
    private void onStartBreaking(StartBreakingBlockEvent event) {
        if (mc.player == null || mc.player.isCreative()) return;
        BlockState state = mc.world.getBlockState(event.blockPos);
        if (!BlockUtils.canBreak(event.blockPos, state)) return;

        event.cancel();
        if (event.blockPos.equals(pos)) return;
        pos = event.blockPos.toImmutable();
        side = event.direction;
        progress = 0;
        wait = 0;
        send(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (pos == null || mc.player == null || mc.world == null) return;
        if (mc.player.getEyePos().distanceTo(Vec3d.ofCenter(pos)) > range.get()) {
            pos = null;
            return;
        }

        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir() || state.isOf(Blocks.BEDROCK)) {
            if (!remine.get()) pos = null;
            return;
        }

        FindItemResult tool = InvUtils.findFastestTool(state);
        int slot = tool.found() && tool.isHotbar() ? tool.slot() : mc.player.getInventory().getSelectedSlot();
        if (progress < 1) progress += BlockUtils.getBreakDelta(slot, state);

        if (wait > 0) wait--;
        if (progress < 1 || wait > 0 || mc.player.isUsingItem()) return;

        // Đổi cúp ngầm đúng lúc vỡ
        InvUtils.swap(slot, true);
        send(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK);
        InvUtils.swapBack();
        mc.player.swingHand(Hand.MAIN_HAND);
        wait = 5; // server chưa phá thì thử lại sau 5 tick
    }

    private void send(PlayerActionC2SPacket.Action action) {
        mc.player.networkHandler.sendPacket(new PlayerActionC2SPacket(action, pos, side));
    }
}
