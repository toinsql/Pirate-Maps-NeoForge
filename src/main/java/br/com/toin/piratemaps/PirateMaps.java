package br.com.toin.piratemaps;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(PirateMaps.ID)
public final class PirateMaps {
    public static final String ID = "pirate_maps";
    static final TagKey<Item> INK = TagKey.create(Registries.ITEM, key("ink"));
    private static final String MAP_ID = "pirate_map_id";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    static final DeferredItem<Item> CHART = ITEMS.register("chart", () -> new ChartItem(new Item.Properties().stacksTo(1)));
    static final DeferredItem<ChartCaseItem> CHART_CASE = ITEMS.register("chart_case",
            () -> new ChartCaseItem(new Item.Properties().stacksTo(1)));
    static final DeferredItem<Item> MAP_PIN = ITEMS.registerSimpleItem("map_pin", new Item.Properties());
    static final DeferredItem<Item> MAP_BRUSH = ITEMS.registerSimpleItem("map_brush", new Item.Properties().stacksTo(1));
    static final DeferredItem<Item> MAP_QUILL = ITEMS.registerSimpleItem("map_quill", new Item.Properties().stacksTo(1));
    static final DeferredItem<RecoveryCompass> RECOVERY_COMPASS = ITEMS.register("recovery_compass",
            () -> new RecoveryCompass(new Item.Properties().stacksTo(1)));
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, ID);
    static final DeferredHolder<MenuType<?>, MenuType<ChartCaseMenu>> CASE_MENU = MENUS.register("chart_case",
            () -> IMenuTypeExtension.create(ChartCaseMenu::new));
    static final DeferredHolder<EntityType<?>, EntityType<MountedChart>> MOUNTED_CHART = ENTITIES.register("mounted_chart",
            () -> EntityType.Builder.<MountedChart>of(MountedChart::new, MobCategory.MISC).sized(1, 1)
                    .clientTrackingRange(12).updateInterval(10).build(key("mounted_chart").toString()));

    public PirateMaps(IEventBus modBus) {
        ITEMS.register(modBus);
        ENTITIES.register(modBus);
        MENUS.register(modBus);
        modBus.addListener(MapNetwork::register);
        modBus.addListener(PirateMaps::addCreativeItems);
        NeoForge.EVENT_BUS.addListener(PirateMaps::importMaps);
        NeoForge.EVENT_BUS.addListener(PirateMaps::survey);
        NeoForge.EVENT_BUS.addListener(PirateMaps::useCartographyTable);
        NeoForge.EVENT_BUS.addListener(ChartCustody::pickUp);
        NeoForge.EVENT_BUS.addListener(ChartCustody::tick);
        NeoForge.EVENT_BUS.addListener(ChartCustody::logOut);
        NeoForge.EVENT_BUS.addListener(ChartCustody::giveChart);
        NeoForge.EVENT_BUS.addListener(ChartPositions::offerHeld);
        NeoForge.EVENT_BUS.addListener(ChartMounts::place);
        NeoForge.EVENT_BUS.addListener(ChartMounts::protectSupport);
        RecoveryCompass.register();
    }

    static ResourceLocation key(String path) {
        return ResourceLocation.fromNamespaceAndPath(ID, path);
    }

    private static void addCreativeItems(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().equals(net.minecraft.world.item.CreativeModeTabs.TOOLS_AND_UTILITIES)) return;
        event.accept(CHART);
        event.accept(CHART_CASE);
        event.accept(MAP_PIN);
        event.accept(MAP_BRUSH);
        event.accept(MAP_QUILL);
    }

    static ItemStack selectedChart(Player player) {
        if (player.getMainHandItem().is(CHART.get())) return player.getMainHandItem();
        if (player.getOffhandItem().is(CHART.get())) return player.getOffhandItem();
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); ++slot) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.is(CHART.get())) return stack;
        }
        return ItemStack.EMPTY;
    }

    static UUID mapId(ItemStack stack) {
        if (!stack.is(CHART.get())) return null;
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.hasUUID(MAP_ID) ? tag.getUUID(MAP_ID) : null;
    }

    private static void useCartographyTable(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        if (player.isShiftKeyDown() || !event.getItemStack().is(CHART.get())
                || !event.getLevel().getBlockState(event.getPos()).is(Blocks.CARTOGRAPHY_TABLE)) return;
        if (player instanceof ServerPlayer serverPlayer) {
            MapDocument map = openDocument(serverPlayer, event.getItemStack());
            if (map != null) MapNetwork.openBench(serverPlayer, map, event.getPos());
        }
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
        event.setCanceled(true);
    }

    static MapDocument openDocument(ServerPlayer player, ItemStack stack) {
        var library = MapLibrary.in(player.serverLevel());
        UUID id = mapId(stack);
        if (id != null) return library.get(id);
        if (!stack.is(CHART.get())) return null;
        MapDocument chart = MapDocument.create(player.getUUID(), dimension(player.level()), player.getBlockX(), player.getBlockZ());
        library.add(chart);
        assignId(stack, chart.id);
        return chart;
    }

    static void assignId(ItemStack stack, UUID id) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putUUID(MAP_ID, id));
    }

    static String dimension(Level level) {
        return level.dimension().location().toString();
    }

    private static final java.util.Map<ServerPlayer, ArtworkNetwork.Held[]> LAST_HELD = new java.util.WeakHashMap<>();

    // Convert before vanilla inventoryTick can survey around the recipient for free.
    private static void importMaps(PlayerTickEvent.Pre event) {
        if (event.getEntity() instanceof ServerPlayer player && !player.isSpectator()) VanillaCharts.receive(player);
    }

    private static void survey(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()) return;
        var previous = LAST_HELD.computeIfAbsent(player, ignored -> new ArtworkNetwork.Held[2]);
        int slot = -1;
        for (var stack : player.getHandSlots()) {
            ++slot;
            var id = mapId(stack);
            var held = id == null ? null : MapLibrary.in(player.serverLevel()).get(id);
            if (held == null) {
                previous[slot] = null;
                continue;
            }
            var last = previous[slot];
            if (last == null || !last.id().equals(id) || last.notes() != held.notes.revision || player.tickCount % 10 == 0) {
                previous[slot] = new ArtworkNetwork.Held(id, held.paper, held.revision, held.notes.revision, held.dimension);
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, previous[slot]);
            }
        }
        if (player.tickCount % 10 != 0) return;
        ItemStack chart = selectedChart(player);
        if (chart.isEmpty()) return;
        ServerLevel level = player.serverLevel();
        BlockPos position = player.blockPosition();
        if (!level.dimensionType().hasCeiling()
                && position.getY() < level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, position.getX(), position.getZ()) - 8
                && !inOpenWater(level, position)) return;

        var map = openDocument(player, chart);
        if (map == null || !map.writable(player.getUUID()) || !map.dimension.equals(dimension(level))) return;
        var library = MapLibrary.in(level);
        int layer = MapDocument.SURFACE;
        var cell = MapDocument.Cell.at(position.getX(), position.getZ(), layer);
        if (map.paper.contains(cell.x(), cell.z()) && !map.terrain.containsKey(cell) && !map.pending.containsKey(cell)) {
            if (map.observe(cell, sample(level, position))) library.setDirty();
        }
        ItemStack ink = findInk(player);
        if (player.isCreative() || !ink.isEmpty() || map.inkCredits > 0) {
            if (VisibleLandmarks.observe(player, map, layer)) library.setDirty();
            // Spend at most a few observations per tick and preserve the route in discovery order.
            for (int i = 0; i < 4 && map.hasPendingTerrain(); ++i) {
                if (map.inkCredits == 0) {
                    if (!player.isCreative()) {
                        ink = findInk(player);
                        if (ink.isEmpty()) break;
                        ink.shrink(1);
                    }
                    map.inkCredits = MapDocument.CELLS_PER_INK;
                }
                if (map.chartNext()) library.setDirty();
            }
        }
    }

    private static boolean inOpenWater(ServerLevel level, BlockPos position) {
        return level.getFluidState(position).is(FluidTags.WATER)
                && position.getY() >= level.getHeight(Heightmap.Types.OCEAN_FLOOR, position.getX(), position.getZ());
    }

    private static ItemStack findInk(ServerPlayer player) {
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); ++slot) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.is(INK)) return stack;
        }
        return ItemStack.EMPTY;
    }

    private static MapDocument.Terrain sample(ServerLevel level, BlockPos position) {
        int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, position.getX(), position.getZ()) - 1;
        BlockPos ground = level.dimensionType().hasCeiling() ? position.below() : position.atY(surfaceY);
        var biome = level.getBiome(ground);
        String key = biome.unwrapKey().map(id -> id.location().toString()).orElse("minecraft:plains");
        var fluid = level.getFluidState(ground);
        if (fluid.is(FluidTags.WATER) || level.getFluidState(position).is(FluidTags.WATER)) return new MapDocument.Terrain(key, "water", ground.getY());
        if (fluid.is(FluidTags.LAVA)) return new MapDocument.Terrain(key, "lava", ground.getY());
        String symbol = TerrainBiomes.symbol(biome, !level.dimensionType().hasCeiling() && surfaceY > level.getSeaLevel() + 68);
        return new MapDocument.Terrain(key, symbol, ground.getY(), CanopySurvey.survey(level, position));
    }

    private static final class ChartItem extends Item {
        private ChartItem(Properties properties) { super(properties); }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack chart = player.getItemInHand(hand);
            if (player instanceof ServerPlayer serverPlayer) {
                MapDocument map = openDocument(serverPlayer, chart);
                if (map != null) MapNetwork.open(serverPlayer, map);
            }
            return InteractionResultHolder.sidedSuccess(chart, level.isClientSide());
        }
    }
}
