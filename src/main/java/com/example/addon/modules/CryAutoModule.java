package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.entity.DamageUtils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.player.Rotations;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.List;

public class CryAutoModule extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Double> range = number("range", 4.5, 1, 6);
    private final Setting<Double> enemyRange = number("enemy-range", 10, 2, 16);
    private final Setting<Double> minDamage = number("min-damage", 6, 0, 36);
    private final Setting<Double> maxSelf = number("max-self-damage", 10, 0, 36);
    private final Setting<Integer> delay = sg.add(new IntSetting.Builder()
        .name("delay").description("Số tick giữa mỗi lần đặt.").defaultValue(1).range(0, 20).sliderRange(0, 10).build());
    private final Setting<Boolean> rotate = sg.add(new BoolSetting.Builder()
        .name("rotate").defaultValue(true).build());
    private final Setting<Integer> refillSlot = sg.add(new IntSetting.Builder()
        .name("refill-slot").description("Ô hotbar nhận crystal lấy từ túi.").defaultValue(9).range(1, 9).sliderRange(1, 9).build());

    private final Setting<Integer> faceHealth = sg.add(new IntSetting.Builder()
        .name("faceplace-health").description("Địch còn máu dưới mức này thì đặt cả khi damage thấp (0 = tắt).")
        .defaultValue(10).range(0, 36).sliderRange(0, 36).build());
    private final Setting<Integer> predict = sg.add(new IntSetting.Builder()
        .name("predict-ticks").description("Đoán trước hướng địch chạy.")
        .defaultValue(2).range(0, 6).sliderRange(0, 6).build());
    private final Setting<Boolean> basePlace = sg.add(new BoolSetting.Builder()
        .name("base-place").description("Tự đặt obsidian làm đế khi không có chỗ.")
        .defaultValue(true).build());

    private final Setting<Boolean> antiSuicide = sg.add(new BoolSetting.Builder()
        .name("anti-suicide").description("Không nổ crystal có thể giết mình.")
        .defaultValue(true).build());

    private int timer;

    public CryAutoModule() {
        super(AddonTemplate.CATEGORY, "cry-auto", "Tự đặt và nổ crystal gần người chơi khác.");
    }

    private Setting<Double> number(String name, double value, double min, double max) {
        return sg.add(new DoubleSetting.Builder().name(name).defaultValue(value).range(min, max).sliderRange(min, max).build());
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;
        if (mc.currentScreen != null || mc.player.isUsingItem()) return;
        if (timer > 0) timer--;

        List<? extends PlayerEntity> targets = mc.world.getPlayers().stream()
            .filter(p -> p != mc.player && p.isAlive() && !Friends.get().isFriend(p)
                && mc.player.distanceTo(p) <= enemyRange.get())
            .toList();
        if (targets.isEmpty()) return;

        // Nổ crystal trước
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof EndCrystalEntity) || !e.isAlive()) continue;
            Vec3d pos = new Vec3d(e.getX(), e.getY(), e.getZ());
            if (mc.player.getEyePos().distanceTo(pos) > range.get() || score(pos, targets) <= 0) continue;
            act(pos, () -> {
                mc.interactionManager.attackEntity(mc.player, e);
                mc.player.swingHand(Hand.MAIN_HAND);
            });
            return;
        }

        if (timer > 0 || !hasCrystal()) return;

        BlockPos best = null;
        double bestDamage = 0;
        int r = (int) Math.ceil(range.get());
        for (BlockPos pos : BlockPos.iterateOutwards(mc.player.getBlockPos(), r, r, r)) {
            if (!mc.world.getBlockState(pos).isOf(Blocks.OBSIDIAN) && !mc.world.getBlockState(pos).isOf(Blocks.BEDROCK)) continue;
            BlockPos up = pos.up();
            if (!mc.world.getBlockState(up).isAir()) continue;
            if (mc.player.getEyePos().distanceTo(Vec3d.ofCenter(pos).add(0, 0.5, 0)) > range.get()) continue;
            Box box = new Box(up.getX(), up.getY(), up.getZ(), up.getX() + 1, up.getY() + 2, up.getZ() + 1);
            if (!mc.world.getOtherEntities(null, box).isEmpty()) continue;

            double damage = score(Vec3d.ofBottomCenter(up), targets);
            if (damage > bestDamage) {
                bestDamage = damage;
                best = pos.toImmutable();
            }
        }
        if (best != null) place(best);
        else if (basePlace.get()) placeBase(targets);
    }

    // Đặt obsidian ngang chân địch, chọn chỗ cho damage cao nhất
    private void placeBase(List<? extends PlayerEntity> targets) {
        FindItemResult obsidian = InvUtils.findInHotbar(Items.OBSIDIAN);
        if (!obsidian.found()) {
            FindItemResult stored = InvUtils.find(Items.OBSIDIAN);
            int slot = refillSlot.get() == 8 ? 6 : 7;
            if (stored.found()) InvUtils.move().from(stored.slot()).toHotbar(slot);
            return;
        }

        BlockPos best = null;
        double bestDamage = 0;
        for (PlayerEntity target : targets) {
            for (Direction side : Direction.Type.HORIZONTAL) {
                BlockPos pos = target.getBlockPos().offset(side).down();
                if (!BlockUtils.canPlace(pos) || !mc.world.getBlockState(pos.up()).isAir()) continue;
                if (mc.player.getEyePos().distanceTo(Vec3d.ofCenter(pos)) > range.get()) continue;
                double damage = score(Vec3d.ofBottomCenter(pos.up()), targets);
                if (damage > bestDamage) {
                    bestDamage = damage;
                    best = pos;
                }
            }
        }
        if (best != null && BlockUtils.place(best, obsidian, rotate.get(), 50)) timer = delay.get();
    }

    // Damage lớn nhất lên địch; 0 nếu yếu quá hoặc nguy hiểm cho mình
    private double score(Vec3d crystal, List<? extends PlayerEntity> targets) {
        double self = DamageUtils.crystalDamage(mc.player, crystal);
        if (self > maxSelf.get()) return 0;
        if (antiSuicide.get() && self >= mc.player.getHealth() + mc.player.getAbsorptionAmount() - 2) return 0;
        double best = 0;
        for (PlayerEntity target : targets) {
            // Dời vụ nổ ngược hướng chạy, tương đương địch đã đi thêm vài tick
            Vec3d moved = crystal.subtract(
                (target.getX() - target.lastX) * predict.get(), 0, (target.getZ() - target.lastZ) * predict.get());
            double damage = DamageUtils.crystalDamage(target, moved);
            boolean face = target.getHealth() + target.getAbsorptionAmount() <= faceHealth.get();
            if (damage >= (face ? 1.5 : minDamage.get())) best = Math.max(best, damage);
        }
        return best;
    }

    private boolean hasCrystal() {
        if (InvUtils.findInHotbar(Items.END_CRYSTAL).found()) return true;
        FindItemResult stored = InvUtils.find(Items.END_CRYSTAL);
        if (stored.found()) InvUtils.move().from(stored.slot()).toHotbar(refillSlot.get() - 1);
        return false;
    }

    private void place(BlockPos base) {
        Vec3d hitPos = Vec3d.ofCenter(base).add(0, 0.5, 0);
        timer = delay.get();
        act(hitPos, () -> {
            FindItemResult crystal = InvUtils.findInHotbar(Items.END_CRYSTAL);
            if (!crystal.found()) return;
            Hand hand = crystal.isOffhand() ? Hand.OFF_HAND : Hand.MAIN_HAND;
            if (hand == Hand.MAIN_HAND) InvUtils.swap(crystal.slot(), true);
            mc.interactionManager.interactBlock(mc.player, hand, new BlockHitResult(hitPos, Direction.UP, base, false));
            mc.player.swingHand(hand);
            if (hand == Hand.MAIN_HAND) InvUtils.swapBack();
        });
    }

    private void act(Vec3d pos, Runnable action) {
        if (rotate.get()) Rotations.rotate(Rotations.getYaw(pos), Rotations.getPitch(pos), action);
        else action.run();
    }
}
