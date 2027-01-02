package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.sound.SoundEvents;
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

    // Ô cúp server đang thấy (-1 = không giả ô nào), màn hình vẫn cầm món cũ
    private int spoofed = -1;
    private boolean stopSent;
    private final Setting<Boolean> sound = sg.add(new BoolSetting.Builder()
        .name("break-sound").description("Kêu ting khi block vỡ.").defaultValue(true).build());

    private boolean solid;
    private BlockPos broken;
    private long brokenAt;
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
        spoofed = -1;
        broken = null;
    }

    @Override
    public void onDeactivate() {
        restore();
        pos = null;
    }

    private void restore() {
        if (spoofed != -1 && mc.player != null) {
            mc.player.networkHandler.sendPacket(
                new UpdateSelectedSlotC2SPacket(mc.player.getInventory().getSelectedSlot()));
        }
        spoofed = -1;
        stopSent = false;
    }

    @EventHandler
    private void onStartBreaking(StartBreakingBlockEvent event) {
        if (mc.player == null || mc.player.isCreative()) return;
        BlockState state = mc.world.getBlockState(event.blockPos);
        if (!BlockUtils.canBreak(event.blockPos, state)) return;

        event.cancel();
        if (event.blockPos.equals(pos)) return;
        restore();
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
            restore();
            pos = null;
            return;
        }
        if (wait > 0) wait--;

        // Đã gửi lệnh đào xong: chờ 2 tick rồi trả lại ô cũ
        if (stopSent) {
            if (wait == 0) {
                restore();
                wait = 5;
            }
            return;
        }

        BlockState state = mc.world.getBlockState(pos);
        if (state.isAir() && solid) {
            // Vừa vỡ: nháy khung xanh, kêu ting
            solid = false;
            broken = pos;
            brokenAt = System.currentTimeMillis();
            if (sound.get()) mc.player.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        }
        if (!state.isAir()) solid = true;
        if (state.isAir() || state.isOf(Blocks.BEDROCK)) {
            restore();
            if (!remine.get()) pos = null;
            return;
        }

        FindItemResult tool = InvUtils.findFastestTool(state);
        int slot = tool.found() && tool.isHotbar() ? tool.slot() : mc.player.getInventory().getSelectedSlot();
        if (progress < 1) progress += BlockUtils.getBreakDelta(slot, state);
        if (progress < 1 || wait > 0 || mc.player.isUsingItem()) return;

        if (spoofed == -1) {
            // Báo server cầm cúp, đợi 2 tick
            spoofed = slot;
            mc.player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(slot));
        } else {
            send(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK);
            mc.player.swingHand(Hand.MAIN_HAND);
            stopSent = true;
        }
        wait = 2;
    }

    // Đỏ = đang đào, vàng = sắp vỡ, xanh lá = vừa vỡ
    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.world == null) return;
        if (pos != null && !mc.world.getBlockState(pos).isAir()) {
            Color color = progress < 1 ? new Color(255, 40, 40, 255) : new Color(255, 220, 0, 255);
            event.renderer.box(pos, new Color(color.r, color.g, color.b, 40 + (int) (80 * Math.min(progress, 1))),
                color, ShapeMode.Both, 0);
        }
        if (broken != null && System.currentTimeMillis() - brokenAt < 700) {
            event.renderer.box(broken, new Color(0, 255, 80, 90), new Color(0, 255, 80, 255), ShapeMode.Both, 0);
        }
    }

    private void send(PlayerActionC2SPacket.Action action) {
        mc.player.networkHandler.sendPacket(new PlayerActionC2SPacket(action, pos, side));
    }
}
