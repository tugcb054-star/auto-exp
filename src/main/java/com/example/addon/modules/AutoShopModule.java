package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.Team;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;

import java.util.ArrayDeque;
import java.util.Locale;

public class AutoShopModule extends Module {
    // Vị trí nút trong GUI "/shop open gear" của KingMC
    private static final int CONFIRM_SLOT = 23;
    private static final int TIMEOUT = 10, MAX_TRIES = 5;

    private enum ShopItem {
        Totem(Items.TOTEM_OF_UNDYING, 13, -1, 1, 3, 36),
        Crystal(Items.END_CRYSTAL, 10, 16, 1, 200, 500),
        Exp(Items.EXPERIENCE_BOTTLE, 16, 16, 1, 200, 500),
        Obsidian(Items.OBSIDIAN, 9, 16, 1, 200, 500),
        Pearl(Items.ENDER_PEARL, 14, 15, 1, 16, 64);

        final Item item;
        final int shopSlot, stackSlot, amount, threshold, maxThreshold;

        ShopItem(Item item, int shopSlot, int stackSlot, int amount, int threshold, int maxThreshold) {
            this.item = item;
            this.shopSlot = shopSlot;
            this.stackSlot = stackSlot;
            this.amount = amount;
            this.threshold = threshold;
            this.maxThreshold = maxThreshold;
        }
    }

    private static class Order {
        final ShopItem type;
        int left;
        boolean stackSet;

        Order(ShopItem type, int left) {
            this.type = type;
            this.left = left;
        }
    }

    private static class Config {
        Setting<Integer> amount, threshold;
        Setting<Boolean> auto;
    }

    private enum State { IDLE, WAIT_SHOP, CLICK_ITEM, WAIT_PAGE, SET_STACK, CONFIRM, WAIT_RESULT }

    private final Setting<Integer> actionDelay;
    private final Setting<Boolean> silent, disableOnDeath, disableOnLog, debug;
    private final long[] lastAuto = new long[ShopItem.values().length];
    private Object lockedWorld;
    private long lockedUntil;
    private int lastStateId;
    private final Config[] configs = new Config[ShopItem.values().length];
    private final ArrayDeque<Order> queue = new ArrayDeque<>();

    private State state = State.IDLE;
    private Order order;
    private int ticks, tries, delay, lastSyncId, countBefore;

    public AutoShopModule() {
        super(AddonTemplate.CATEGORY, "auto-shop", "Tự mua đồ trong /shop của KingMC.");

        SettingGroup sg = settings.getDefaultGroup();
        actionDelay = sg.add(new IntSetting.Builder()
            .name("action-delay").description("Số tick giữa mỗi lần click.")
            .defaultValue(4).range(0, 20).sliderRange(0, 10).build());
        silent = sg.add(new BoolSetting.Builder()
            .name("silent").description("Ẩn GUI shop khi đang mua.")
            .defaultValue(true).build());
        disableOnDeath = sg.add(new BoolSetting.Builder()
            .name("disable-on-death").description("Chết thì tắt mọi tự mua.")
            .defaultValue(false).build());
        disableOnLog = sg.add(new BoolSetting.Builder()
            .name("disable-on-log").description("Thoát server thì tắt mọi tự mua.")
            .defaultValue(false).build());
        debug = sg.add(new BoolSetting.Builder()
            .name("debug").description("Ghi từng bước mua vào log.")
            .defaultValue(false).build());

        for (ShopItem type : ShopItem.values()) {
            SettingGroup group = settings.createGroup(type.name());
            String id = type.name().toLowerCase(Locale.ROOT);
            Config c = new Config();

            group.add(new KeybindSetting.Builder()
                .name(id + "-key").description("Phím mua " + type.name() + ".")
                .defaultValue(Keybind.none())
                .action(() -> enqueue(type))
                .build());
            c.amount = group.add(new IntSetting.Builder()
                .name(id + (type == ShopItem.Totem ? "-amount" : "-stacks"))
                .description(type == ShopItem.Totem ? "Số totem mỗi lần mua." : "Số stack mỗi lần mua.")
                .defaultValue(type.amount).range(1, 36).sliderRange(1, 10).build());
            c.auto = group.add(new BoolSetting.Builder()
                .name(id + "-auto").description("Tự mua khi còn ít hơn ngưỡng.")
                .defaultValue(false).build());
            c.threshold = group.add(new IntSetting.Builder()
                .name(id + "-threshold").description("Ngưỡng tự mua (số vật phẩm).")
                .defaultValue(type.threshold).range(1, type.maxThreshold).sliderRange(1, type.maxThreshold)
                .visible(c.auto::get).build());

            group.add(new KeybindSetting.Builder()
                .name(id + "-auto-key").description("Phím bật/tắt tự mua.")
                .defaultValue(Keybind.none())
                .action(() -> c.auto.set(!c.auto.get()))
                .build());

            configs[type.ordinal()] = c;
        }
    }

    public static boolean shouldHideShopGui() {
        Modules modules = Modules.get();
        if (modules == null) return false;
        AutoShopModule m = modules.get(AutoShopModule.class);
        return m != null && m.isActive() && m.silent.get() && m.state != State.IDLE;
    }

    @Override
    public void onActivate() {
        reset();
        lockedWorld = null;
    }

    @Override
    public void onDeactivate() {
        if (state != State.IDLE) closeShop();
        reset();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        if (disableOnLog.get()) disableAuto();
        reset();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null) return;

        if (!mc.player.isAlive()) {
            if (disableOnDeath.get()) disableAuto();
            if (state != State.IDLE) abort("Bạn đã chết.");
            else queue.clear();
            return;
        }

        if (state == State.IDLE) {
            boolean screenOk = mc.currentScreen == null
                || (silent.get() && !(mc.currentScreen instanceof HandledScreen<?>));
            if (!screenOk) return;
            if (queue.isEmpty()) checkThresholds();
            if (!queue.isEmpty()) startNext();
            return;
        }

        ScreenHandler handler = mc.player.currentScreenHandler;
        boolean open = handler != mc.player.playerScreenHandler;
        boolean newWindow = open && handler.syncId != lastSyncId;

        // Chờ cửa sổ mới, không tính action-delay
        if (state == State.WAIT_SHOP || state == State.WAIT_PAGE) {
            if (newWindow) {
                lastSyncId = handler.syncId;
                if (state == State.WAIT_SHOP) setState(State.CLICK_ITEM);
                else setState(order.type.stackSlot >= 0 && !order.stackSet ? State.SET_STACK : State.CONFIRM);
            } else if (++ticks >= TIMEOUT) retry();
            return;
        }

        if (delay > 0) {
            delay--;
            return;
        }

        // Sau khi xác nhận: chờ server cập nhật, tối đa 10 tick (0,5 giây)
        if (state == State.WAIT_RESULT) {
            boolean updated = order.left > 0
                ? open && handler.getRevision() != lastStateId
                : count(order.type.item) > countBefore;
            if (!updated && ++ticks < TIMEOUT) return;

            if (order.left > 0) {
                if (!open) abort("Shop bị đóng.");
                else if (!hasSpace(order.type.item)) abort("Túi đồ đầy.");
                else setState(State.CONFIRM);
            } else if (!queue.isEmpty()) {
                startNext();
            } else {
                closeShop();
                order = null;
                state = State.IDLE;
            }
            return;
        }

        if (!open) {
            abort("Shop bị đóng.");
            return;
        }

        switch (state) {
            case CLICK_ITEM -> {
                if (!hasItem(handler, order.type.shopSlot) && ++ticks < TIMEOUT) return;
                click(handler, order.type.shopSlot);
                setState(State.WAIT_PAGE);
            }
            case SET_STACK -> {
                click(handler, order.type.stackSlot);
                order.stackSet = true;
                setState(State.CONFIRM);
            }
            case CONFIRM -> {
                if (!hasItem(handler, CONFIRM_SLOT) && ++ticks < TIMEOUT) return;
                countBefore = count(order.type.item);
                lastStateId = handler.getRevision();
                click(handler, CONFIRM_SLOT);
                order.left--;
                setState(State.WAIT_RESULT);
            }
            default -> {}
        }
    }

    private void retry() {
        if (++tries >= MAX_TRIES) {
            lockedWorld = mc.world;
            lockedUntil = System.currentTimeMillis() + 30_000;
            abort("Không mở được shop (đang combat?).");
        } else openShop();
    }

    // Cho king-totem gọi mua totem, được ưu tiên
    public void buyTotemNow(int amount) {
        if (!isActive() || mc.player == null || !onKingMC() || !canShop()) return;
        if (order != null && order.type == ShopItem.Totem) return;
        if (queue.stream().anyMatch(o -> o.type == ShopItem.Totem)) return;
        long now = System.currentTimeMillis();
        int i = ShopItem.Totem.ordinal();
        if (now - lastAuto[i] < 2000) return;
        lastAuto[i] = now;
        queue.addFirst(new Order(ShopItem.Totem, Math.min(amount, 36)));
    }

    public boolean isBusy() {
        return isActive() && (state != State.IDLE || !queue.isEmpty());
    }

    // Cho auto-kit gọi mua; trả về false nếu shop không bán món này hoặc chưa mua được
    public boolean buyNow(Item item, int missing) {
        if (!isActive() || mc.player == null || !onKingMC() || !canShop()) return false;
        for (ShopItem type : ShopItem.values()) {
            if (type.item != item) continue;
            int amount = type == ShopItem.Totem ? missing : (missing + item.getMaxCount() - 1) / item.getMaxCount();
            queue.add(new Order(type, Math.min(amount, 36)));
            return true;
        }
        return false;
    }

    private void enqueue(ShopItem type) {
        if (mc.player == null || !onKingMC()) {
            warning("Chỉ hoạt động khi vào bằng kingmc.vn hoặc java.kingmc.vn.");
            return;
        }
        if (order != null && order.type == type) return;
        if (queue.stream().anyMatch(o -> o.type == type)) return;
        if (!canShop()) return;
        Order next = new Order(type, configs[type.ordinal()].amount.get());
        // Totem được ưu tiên lên đầu hàng đợi
        if (type == ShopItem.Totem) queue.addFirst(next);
        else queue.addLast(next);
    }

    private void checkThresholds() {
        long now = System.currentTimeMillis();
        for (ShopItem type : ShopItem.values()) {
            Config c = configs[type.ordinal()];
            int i = type.ordinal();
            if (!c.auto.get() || count(type.item) >= c.threshold.get() || now - lastAuto[i] < 2000) continue;
            if (!onKingMC() || !canShop()) return;
            lastAuto[i] = now;
            enqueue(type);
            return;
        }
    }

    // Không mua khi đang ở hub/login, túi đầy, hoặc vừa mở shop thất bại
    private boolean canShop() {
        if (mc.world == lockedWorld && System.currentTimeMillis() < lockedUntil) return false;
        if (inHubOrLogin()) return false;

        ScreenHandler handler = mc.player.currentScreenHandler;
        if (!handler.getCursorStack().isEmpty()) {
            // Giống bản gốc: thả món đang kẹt trên con trỏ
            mc.interactionManager.clickSlot(handler.syncId, -999, 0, SlotActionType.PICKUP, mc.player);
            return false;
        }
        return true;
    }

    public boolean inHubOrLogin() {
        var board = mc.world.getScoreboard();
        var sidebar = board.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (sidebar == null) return false;
        for (var entry : board.getScoreboardEntries(sidebar)) {
            String line = Team.decorateName(board.getScoreHolderTeam(entry.owner()), entry.name()).getString();
            if (line.contains("/dk ") || line.contains("/dn ")) return true;
        }
        return false;
    }

    private void disableAuto() {
        for (Config c : configs) c.auto.set(false);
    }

    @Override
    public String getInfoString() {
        return order == null ? null : order.type.name() + " " + order.left;
    }

    private void startNext() {
        order = queue.poll();
        if (!hasSpace(order.type.item)) {
            abort("Túi đồ đầy.");
            return;
        }
        startOrder();
    }

    private void startOrder() {
        tries = 0;
        openShop();
    }

    private void openShop() {
        closeShop();
        lastSyncId = -1;
        setState(State.WAIT_SHOP);
        log("shop open gear: " + order.type);
        mc.player.networkHandler.sendChatCommand("shop open gear");
    }

    private void setState(State next) {
        state = next;
        ticks = 0;
        delay = actionDelay.get();
    }

    private void log(String text) {
        if (debug.get()) AddonTemplate.LOG.info("[AutoShop] " + text);
    }

    private void click(ScreenHandler handler, int slot) {
        log("click slot " + slot + " state " + state);
        if (slot >= handler.slots.size()) return;
        mc.interactionManager.clickSlot(handler.syncId, slot, 0, SlotActionType.PICKUP, mc.player);
    }

    private boolean hasItem(ScreenHandler handler, int slot) {
        return slot < handler.slots.size() && !handler.getSlot(slot).getStack().isEmpty();
    }

    private void closeShop() {
        if (mc.player != null && mc.player.currentScreenHandler != mc.player.playerScreenHandler) {
            mc.player.closeHandledScreen();
        }
    }

    private void abort(String reason) {
        warning(reason);
        if (mc.player != null) mc.player.currentScreenHandler.setCursorStack(ItemStack.EMPTY);
        closeShop();
        reset();
    }

    private void reset() {
        state = State.IDLE;
        order = null;
        queue.clear();
    }

    private int count(Item item) {
        ItemStack offhand = mc.player.getOffHandStack();
        int total = offhand.isOf(item) ? offhand.getCount() : 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isOf(item)) total += stack.getCount();
        }
        return total;
    }

    private boolean hasSpace(Item item) {
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isEmpty() || (stack.isOf(item) && stack.getCount() < roomLimit(stack.getMaxCount()))) return true;
        }
        return false;
    }

    private static int roomLimit(int max) {
        return max == 64 ? 55 : max == 16 ? 11 : max;
    }

    private boolean onKingMC() {
        if (mc.getCurrentServerEntry() == null) return false;
        String host = mc.getCurrentServerEntry().address.toLowerCase(Locale.ROOT).split(":")[0];
        return host.equals("kingmc.vn") || host.equals("java.kingmc.vn");
    }
}
