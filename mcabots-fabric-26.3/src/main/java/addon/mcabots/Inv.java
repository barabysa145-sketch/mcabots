package addon.mcabots;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.*;

/** Инвентарь жителя: 0-35 как у игрока (0 - в руке), 36-39 броня, 40 вторая рука. */
final class Inv {
    static final int SIZE = 45;
    private static AttachmentType<List<ItemStack>> TYPE;
    private static final Set<Mob> OWNERS = new HashSet<>();
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST,
            EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND};

    private static final Map<UUID, Integer> SELECTED = new HashMap<>();

    static int selected(Mob mob) {
        return SELECTED.getOrDefault(mob.getUUID(), 0);
    }

    static void select(Mob mob, int slot) {
        SELECTED.put(mob.getUUID(), slot);
    }

    static Set<Mob> owners() {
        return OWNERS;
    }

    static boolean writing;

    static boolean managed(Mob mob) {
        return TYPE != null && mob.getAttached(TYPE) != null;
    }

    static void init() {
        TYPE = AttachmentRegistry.createPersistent(
                Identifier.fromNamespaceAndPath("mcabots", "inventory"), ItemStack.OPTIONAL_CODEC.listOf());
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Mob mob && mob.getAttached(TYPE) != null) {
                OWNERS.add(mob);
                Chat.watch(mob);
            }
        });
    }

    /** Возвращает изменяемый список или null, если инвентаря ещё нет. */
    static List<ItemStack> get(Mob mob) {
        List<ItemStack> saved = mob.getAttached(TYPE);
        if (saved == null) return null;
        List<ItemStack> list = new ArrayList<>(saved);
        while (list.size() < SIZE) list.add(ItemStack.EMPTY);
        return list;
    }

    static void set(Mob mob, List<ItemStack> items) {
        mob.setAttached(TYPE, new ArrayList<>(items));
        OWNERS.add(mob);
    }

    static void copyFrom(Mob mob, ServerPlayer bot) {
        List<ItemStack> items = new ArrayList<>(Collections.nCopies(SIZE, ItemStack.EMPTY));
        for (int i = 0; i < 36; i++) items.set(i, bot.getInventory().getItem(i).copy());
        select(mob, bot.getInventory().getSelectedSlot());
        for (int i = 0; i < SLOTS.length; i++) items.set(36 + i, bot.getItemBySlot(SLOTS[i]).copy());
        set(mob, items);
    }

    /** Каждый тик возвращает вещи на место, если MCA их снял. */
    static void tick() {
        OWNERS.removeIf(mob -> !mob.isAlive() || mob.isRemoved());
        for (Mob mob : OWNERS) {
            List<ItemStack> items = get(mob);
            if (items == null) continue;
            // тотем израсходован - берём новый из инвентаря
            if (items.get(40).isEmpty()) {
                for (int i = 1; i < 36; i++) {
                    if (items.get(i).is(Items.TOTEM_OF_UNDYING)) {
                        Collections.swap(items, i, 40);
                        set(mob, items);
                        break;
                    }
                }
            }
            put(mob, EquipmentSlot.MAINHAND, items.get(selected(mob)));
            for (int i = 0; i < SLOTS.length; i++) put(mob, SLOTS[i], items.get(36 + i));
        }
    }

    static void put(Mob mob, EquipmentSlot slot, ItemStack stack) {
        if (mob.getItemBySlot(slot) == stack) return;
        writing = true;
        try {
            mob.setItemSlot(slot, stack);
        } finally {
            writing = false;
        }
    }

    static void open(ServerPlayer player, Mob mob) {
        class View extends SimpleContainer {
            boolean loading = true;
            View() { super(SIZE); }
            @Override
            public void setChanged() {
                super.setChanged();
                if (loading) return;
                List<ItemStack> items = new ArrayList<>();
                for (int i = 0; i < SIZE; i++) items.add(getItem(i));
                Inv.set(mob, items);
            }
        }
        View view = new View();
        List<ItemStack> items = get(mob);
        if (items == null) {
            items = new ArrayList<>(Collections.nCopies(SIZE, ItemStack.EMPTY));
            items.set(0, mob.getMainHandItem().copy());
            for (int i = 0; i < SLOTS.length; i++) items.set(36 + i, mob.getItemBySlot(SLOTS[i]).copy());
            set(mob, items);
        }
        for (int i = 0; i < SIZE; i++) view.setItem(i, items.get(i));
        view.loading = false;
        player.openMenu(new SimpleMenuProvider(
                (id, playerInv, p) -> new ChestMenu(MenuType.GENERIC_9x5, id, playerInv, view, 5),
                Component.literal("Инвентарь: " + mob.getName().getString())));
    }
}
