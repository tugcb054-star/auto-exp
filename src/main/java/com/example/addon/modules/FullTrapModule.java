package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class FullTrapModule extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<Integer> perTick = sg.add(new IntSetting.Builder()
        .name("blocks-per-tick").description("Số block đặt tối đa mỗi tick.")
        .defaultValue(4).range(1, 8).sliderRange(1, 8).build());
    private final Setting<Boolean> head = sg.add(new BoolSetting.Builder()
        .name("head").description("Che cả trên đầu.").defaultValue(true).build());
    private final Setting<Boolean> rotate = sg.add(new BoolSetting.Builder()
        .name("rotate").description("Xoay về phía block khi đặt.").defaultValue(true).build());

    private int startY;

    public FullTrapModule() {
        super(AddonTemplate.CATEGORY, "full-trap", "Bọc obsidian kín quanh người.");
    }

    @Override
    public void onActivate() {
        if (mc.player != null) startY = mc.player.getBlockPos().getY();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        // Nhảy hoặc ném ngọc sang độ cao khác thì tự tắt
        if (mc.player.getBlockPos().getY() != startY) {
            toggle();
            return;
        }

        FindItemResult obsidian = InvUtils.findInHotbar(Items.OBSIDIAN);
        if (!obsidian.found()) return;

        int placed = 0;
        for (BlockPos pos : targets()) {
            if (placed >= perTick.get()) return;
            if (BlockUtils.place(pos, obsidian, rotate.get(), 50)) placed++;
        }
    }

    // Đặt từ dưới lên để block sau có chỗ kê. Tính mọi ô mà hitbox đang chiếm (1, 2 hoặc 4 ô)
    private List<BlockPos> targets() {
        Box box = mc.player.getBoundingBox();
        int y0 = mc.player.getBlockPos().getY();

        Set<BlockPos> inside = new LinkedHashSet<>();
        for (int x = MathHelper.floor(box.minX + 0.001); x <= MathHelper.floor(box.maxX - 0.001); x++) {
            for (int z = MathHelper.floor(box.minZ + 0.001); z <= MathHelper.floor(box.maxZ - 0.001); z++) {
                inside.add(new BlockPos(x, y0, z));
            }
        }

        Set<BlockPos> ring = new LinkedHashSet<>();
        for (BlockPos cell : inside) {
            for (Direction side : Direction.Type.HORIZONTAL) {
                BlockPos next = cell.offset(side);
                if (!inside.contains(next)) ring.add(next);
            }
        }

        List<BlockPos> list = new ArrayList<>();
        for (BlockPos cell : inside) list.add(cell.down());
        for (int y = -1; y <= 1; y++) {
            for (BlockPos pos : ring) list.add(pos.up(y));
        }
        if (head.get()) {
            // Một block kê ở cạnh rồi mới tới nóc
            list.add(inside.iterator().next().north().up(2));
            for (BlockPos cell : inside) list.add(cell.up(2));
        }
        return list;
    }
}
