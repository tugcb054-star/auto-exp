package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.StringJoiner;

public class AutoKitModule extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();
    private final Setting<String> kit = sg.add(new StringSetting.Builder()
        .name("kit").description("Kit đã lưu (tự ghi, đừng sửa).").defaultValue("").build());
    private final Setting<Boolean> save = sg.add(new BoolSetting.Builder()
        .name("save-kit").description("Bật để lưu túi đồ hiện tại làm kit.")
        .defaultValue(false).onChanged(this::onSave).build());
    private final Setting<Integer> delay = sg.add(new IntSetting.Builder()
        .name("delay").description("Số tick giữa mỗi lần xếp.")
        .defaultValue(1).range(0, 10).sliderRange(0, 10).build());

    private final Setting<Boolean> dropExtra = sg.add(new BoolSetting.Builder()
        .name("drop-extra").description("Vứt đồ ngoài kit và đồ dư. Bật cẩn thận!")
        .defaultValue(false).build());

    private final Map<Item, Integer> tries = new HashMap<>();
    private int timer, moves;

    public AutoKitModule() {
        super(AddonTemplate.CATEGORY, "auto-kit", "Tự mua đồ còn thiếu và xếp đúng kit đã lưu.");
    }

    private void onSave(boolean value) {
        if (!value || mc.player == null) return;
        StringJoiner joiner = new StringJoiner(",");
        for (int i = 0; i < 36; i++) {
            joiner.add(Registries.ITEM.getId(mc.player.getInventory().getStack(i).getItem()).toString());
        }
        kit.set(joiner.toString());
        info("Đã lưu kit.");
        save.set(false);
    }

    @Override
    public void onActivate() {
        tries.clear();
        timer = 0;
        moves = 0;
        if (kit.get().isEmpty()) {
            warning("Chưa lưu kit. Bật save-kit trước.");
            toggle();
            return;
        }
        AutoShopModule shop = Modules.get().get(AutoShopModule.class);
        if (!shop.isActive()) shop.toggle();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || !mc.player.isAlive()) return;

        AutoShopModule shop = Modules.get().get(AutoShopModule.class);
        if (shop.isBusy() || mc.currentScreen != null) return;
        if (timer > 0) {
            timer--;
            return;
        }

        String[] ids = kit.get().split(",");
        if (ids.length != 36) {
            warning("Kit lưu bị lỗi, hãy lưu lại.");
            toggle();
            return;
        }
        Item[] want = new Item[36];
        Map<Item, Integer> need = new HashMap<>();
        for (int i = 0; i < 36; i++) {
            want[i] = Registries.ITEM.get(Identifier.of(ids[i]));
            if (want[i] != Items.AIR) need.merge(want[i], want[i].getMaxCount(), Integer::sum);
        }

        // 0. Vứt món không có trong kit trước để có chỗ mua
        if (dropExtra.get()) {
            for (int i = 0; i < 36; i++) {
                Item item = stack(i).getItem();
                if (item != Items.AIR && !need.containsKey(item)) {
                    drop(i);
                    return;
                }
            }
        }

        // 1. Mua đủ trước (mỗi món thử tối đa 2 lần)
        for (var entry : need.entrySet()) {
            Item item = entry.getKey();
            int missing = entry.getValue() - count(item);
            if (missing <= 0 || tries.getOrDefault(item, 0) >= 2) continue;
            if (shop.buyNow(item, missing)) {
                tries.merge(item, 1, Integer::sum);
                return;
            }
        }

        // 2. Xếp vào đúng ô
        if (moves < 80) {
            for (int i = 0; i < 36; i++) {
                if (want[i] == Items.AIR) continue;
                ItemStack now = stack(i);
                if (now.isOf(want[i]) && now.getCount() >= now.getMaxCount()) continue;

                int from = source(want, i);
                if (from == -1) continue;
                InvUtils.move().from(from).to(i);
                moves++;
                timer = delay.get();
                return;
            }
        }

        // 3. Vứt phần dư nằm ở ô mà kit để trống
        if (dropExtra.get()) {
            for (int i = 0; i < 36; i++) {
                if (want[i] == Items.AIR && !stack(i).isEmpty()) {
                    drop(i);
                    return;
                }
            }
        }

        info("Xong kit.");
        toggle();
    }

    private void drop(int slot) {
        InvUtils.drop().slot(slot);
        timer = delay.get();
    }

    // Tìm ô để lấy đồ: ưu tiên ô ngoài kit, stack lớn nhất
    private int source(Item[] want, int target) {
        boolean sameItem = stack(target).isOf(want[target]);
        int best = -1, bestCount = 0;
        for (int j = 0; j < 36; j++) {
            ItemStack s = stack(j);
            if (j == target || !s.isOf(want[target])) continue;
            // Không rút từ ô đã đúng kit (trừ khi ô đó nằm sau ô đang xếp và ô này còn trống)
            if (want[j] == want[target] && (sameItem || j < target)) continue;
            if (s.getCount() > bestCount) {
                best = j;
                bestCount = s.getCount();
            }
        }
        return best;
    }

    private ItemStack stack(int slot) {
        return mc.player.getInventory().getStack(slot);
    }

    private int count(Item item) {
        int total = 0;
        for (int i = 0; i < 36; i++) {
            if (stack(i).isOf(item)) total += stack(i).getCount();
        }
        return total;
    }
}
