package addon.mcabots;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.*;

/** Самостоятельность жителей: цели, выбор стиля, богатство и покупки. */
final class Brain {
    private static int ticks;

    private static final Map<String, Double> PRICES = Map.ofEntries(
            Map.entry("iron_ingot", 2.0), Map.entry("diamond", 4.0), Map.entry("gold_ingot", 3.0),
            Map.entry("emerald", 4.2), Map.entry("iron_block", 18.0), Map.entry("diamond_block", 36.0),
            Map.entry("gold_block", 27.0), Map.entry("emerald_block", 37.8),
            Map.entry("netherite_ingot", 50.0), Map.entry("netherite_block", 450.0),
            Map.entry("netherite_sword", 55.0), Map.entry("mace", 250.0), Map.entry("netherite_pickaxe", 55.0),
            Map.entry("wind_charge", 1.0), Map.entry("ender_pearl", 18.0 / 16), Map.entry("netherite_hoe", 59.0));

    /** Это житель меняет на полезные вещи. */
    private static final Set<String> MONEY = Set.of("iron_ingot", "diamond", "gold_ingot", "emerald",
            "iron_block", "diamond_block", "gold_block", "emerald_block", "netherite_ingot", "netherite_block");

    static void tick(MinecraftServer server, Map<LivingEntity, Fight> fights) {
        if (++ticks % 10 != 0) return;
        for (Mob mob : Inv.owners()) {
            if (mob.isRemoved() || !mob.isAlive() || fights.containsKey(mob)) continue;
            String age = Mca.age(mob);
            if (!age.equals("ADULT") && !age.equals("TEEN")) continue;
            LivingEntity enemy = mob.getLastHurtByMob();
            if (enemy instanceof net.minecraft.world.entity.player.Player) enemy = null;
            if (enemy == null || !enemy.isAlive() || enemy.distanceTo(mob) > 24) {
                enemy = mob.level().getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(16, 8, 16),
                                m -> m instanceof Enemy && m.isAlive() && mob.hasLineOfSight(m)).stream()
                        .min(Comparator.comparingDouble(mob::distanceTo)).orElse(null);
            }
            if (enemy != null) fights.put(mob, new Fight(enemy));
        }
        if (ticks % 36000 == 0) Inv.owners().forEach(Brain::shop);
    }

    private static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
    }

    private static boolean has(List<ItemStack> items, String kind) {
        return items.stream().anyMatch(s -> Fight.is(s, kind));
    }

    /** Лучший стиль, для которого есть все предметы. */
    static Fight.Style best(LivingEntity self) {
        List<ItemStack> items = new ArrayList<>();
        if (self instanceof Mob mob) {
            List<ItemStack> inv = Inv.get(mob);
            if (inv != null) items.addAll(inv);
        } else if (self instanceof net.minecraft.server.level.ServerPlayer bot) {
            for (int i = 0; i < 36; i++) items.add(bot.getInventory().getItem(i));
            items.add(bot.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST));
        }
        if (!has(items, "mace")) return Fight.Style.SWORD;
        boolean elytra = items.stream().anyMatch(s -> Fight.is(s, "elytra") && s.getDamageValue() < s.getMaxDamage() - 1);
        if (elytra && has(items, "chestplate") && has(items, "firework_rocket")) return Fight.Style.ELYTRA_MACE;
        boolean lunge = items.stream().anyMatch(s -> Fight.is(s, "spear") && Fight.level(s, "lunge") >= 3);
        boolean empty = items.stream().limit(36).anyMatch(ItemStack::isEmpty);
        if (lunge && empty && has(items, "wind_charge")) return Fight.Style.SPEAR_MACE;
        return Fight.Style.MACE;
    }

    static double wealth(Mob mob) {
        List<ItemStack> items = Inv.get(mob);
        if (items == null) return 0;
        double sum = 0;
        for (ItemStack s : items) if (!s.isEmpty()) sum += PRICES.getOrDefault(id(s), 0.0) * s.getCount();
        return Math.round(sum * 10) / 10.0;
    }

    static String style(Mob mob, String line) {
        double w = wealth(mob);
        if (w < 50) return "Эм... " + line;
        if (w < 300) return line;
        if (w < 1000) return "Послушай-ка. " + line;
        return "Со всем уважением к моему состоянию: " + line + " Извольте учесть.";
    }

    static void nametag(MinecraftServer server, Mob mob) {
        var board = server.getScoreboard();
        String name = "mw" + mob.getUUID().toString().substring(0, 13);
        var team = board.getPlayerTeam(name);
        if (team == null) team = board.addPlayerTeam(name);
        team.setPlayerSuffix(Component.literal(" [" + wealth(mob) + "]").withStyle(s -> s.withColor(0xFFD700).withBold(true)));
        mob.setCustomNameVisible(true);
        board.addPlayerToTeam(mob.getScoreboardName(), team);
    }

    private static ItemStack enchanted(Mob mob, Item item, ResourceKey<Enchantment> first, int a,
                                       ResourceKey<Enchantment> second, int b) {
        var registry = mob.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        ItemStack stack = new ItemStack(item);
        stack.enchant(registry.getOrThrow(first), a);
        if (second != null) stack.enchant(registry.getOrThrow(second), b);
        return stack;
    }

    /** Раз в 30 минут: одна покупка за ценности из инвентаря. */
    private static void shop(Mob mob) {
        List<ItemStack> items = Inv.get(mob);
        if (items == null) return;
        double money = 0;
        for (ItemStack s : items) if (MONEY.contains(id(s))) money += PRICES.get(id(s)) * s.getCount();
        int free = -1;
        for (int i = 0; i < 36 && free < 0; i++) if (items.get(i).isEmpty()) free = i;

        List<ItemStack> goods = new ArrayList<>();
        if (!has(items, "mace")) goods.add(enchanted(mob, Items.MACE, Enchantments.DENSITY, 5, Enchantments.WIND_BURST, 2));
        if (!has(items, "netherite_sword")) goods.add(enchanted(mob, Items.NETHERITE_SWORD, Enchantments.SHARPNESS, 5, Enchantments.FIRE_ASPECT, 2));
        if (!has(items, "netherite_pickaxe")) goods.add(enchanted(mob, Items.NETHERITE_PICKAXE, Enchantments.EFFICIENCY, 5, null, 0));
        if (!has(items, "netherite_hoe")) goods.add(enchanted(mob, Items.NETHERITE_HOE, Enchantments.FORTUNE, 5, null, 0));
        goods.add(new ItemStack(Items.WIND_CHARGE, 16));
        goods.add(new ItemStack(Items.ENDER_PEARL, 16));
        double budget = money;
        goods.removeIf(g -> PRICES.get(id(g)) * g.getCount() > budget + 0.01);
        if (free < 0 || goods.isEmpty()) return;

        ItemStack bought = goods.get(mob.getRandom().nextInt(goods.size()));
        double price = PRICES.get(id(bought)) * bought.getCount();
        while (price > 0.01) {
            ItemStack pay = null;
            // сначала самая мелкая вещь, которой хватит целиком, иначе самая дорогая
            for (ItemStack s : items) {
                if (s.isEmpty() || !MONEY.contains(id(s))) continue;
                if (pay == null) { pay = s; continue; }
                double v = PRICES.get(id(s)), best = PRICES.get(id(pay));
                boolean better = v >= price ? (best < price || v < best) : (best < price && v > best);
                if (better) pay = s;
            }
            if (pay == null) return;
            price -= PRICES.get(id(pay));
            pay.shrink(1);
        }
        items.set(free, bought);
        Inv.set(mob, items);
    }
}
