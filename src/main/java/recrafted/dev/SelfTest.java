package recrafted.dev;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import recrafted.ModRegistry;
import recrafted.Recrafted;
import recrafted.entity.PropEntity;
import recrafted.mission.Mission;
import recrafted.mission.MissionManager;
import recrafted.mission.MissionState;
import recrafted.npc.NpcEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Headless smoke test, enabled with -Drecrafted.selftest=true on a dedicated server.
 * Loads the whole island, starts the contract without a player, lets the town run for
 * a while and logs how the cast is doing, then exercises the objectives and stops the server.
 */
@Mod.EventBusSubscriber(modid = Recrafted.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SelfTest {
    private static final Logger LOG = LogManager.getLogger("recrafted-selftest");
    private static final boolean ENABLED = Boolean.getBoolean("recrafted.selftest");
    private static final int RUN_TICKS = Integer.getInteger("recrafted.selftest.ticks", 2400);
    private static final String MISSION = System.getProperty("recrafted.selftest.mission", "corvara");
    private static boolean kooAboard, phaseOne;
    private static double tourMoved;
    @org.jetbrains.annotations.Nullable private static NpcEntity stoveVictim;
    @org.jetbrains.annotations.Nullable private static PropEntity deckProp;
    @org.jetbrains.annotations.Nullable private static recrafted.boat.CanalBoat deckBoat;
    private static final Map<Integer, Vec3> boatStart = new HashMap<>();
    private static int ticks = -1;
    private static final Map<Integer, Vec3> startPos = new HashMap<>();

    private SelfTest() {}

    @SubscribeEvent
    public static void started(ServerStartedEvent e) {
        if (!ENABLED) return;
        MinecraftServer server = e.getServer();
        ServerLevel level = level(server);
        if (level == null) {
            LOG.error("SELFTEST FAIL: mission dimension missing");
            server.halt(false);
            return;
        }
        int ncx = MISSION.equals("corvara") ? 20 : 24, ncz = MISSION.equals("corvara") ? 18 : 20;
        for (int cx = 0; cx < ncx; cx++) for (int cz = 0; cz < ncz; cz++) level.setChunkForced(cx, cz, true);
        MissionManager.begin(level);
        ticks = 0;
        LOG.info("SELFTEST started: {} NPCs and {} props queued", MissionState.get(level).pendingNpcs.size(),
                MissionState.get(level).pendingProps.size());
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent e) {
        if (!ENABLED || ticks < 0 || e.phase != TickEvent.Phase.END) return;
        MinecraftServer server = e.getServer();
        ServerLevel level = level(server);
        if (level == null) return;
        ticks++;
        if (ticks % 400 == 0 || ticks == RUN_TICKS) {
            List<NpcEntity> npcs = new ArrayList<>();
            int props = 0;
            for (Entity en : level.getAllEntities()) {
                if (en instanceof NpcEntity n) npcs.add(n);
                else if (en instanceof PropEntity) props++;
            }
            int moved = 0, fell = 0;
            for (NpcEntity n : npcs) {
                Vec3 s = startPos.computeIfAbsent(n.getId(), k -> n.position());
                if (s.distanceToSqr(n.position()) > 4) moved++;
                if (n.getY() < 30) fell++;
            }
            MissionState st = MissionState.get(level);
            LOG.info("SELFTEST t={} npcs={} props={} pending={}/{} movedFromStart={} belowY30={} arrivals={} unsticks={}",
                    ticks, npcs.size(), props, st.pendingNpcs.size(), st.pendingProps.size(), moved, fell,
                    NpcEntity.statArrivals, NpcEntity.statUnsticks);
        }
        Mission cur = Mission.byId(MISSION);
        if (ticks == RUN_TICKS - 100 && cur.clock != null) {
            // jump the clock to the sixteenth minute: the sale has started
            MissionState.get(level).startTick = level.getGameTime() - 16L * 20 * cur.clock.secondsPerMinute();
        }
        if (!MISSION.equals("corvara")) {
            for (Entity en : level.getAllEntities()) {
                if (en instanceof recrafted.boat.CanalBoat b) {
                    Vec3 s0 = boatStart.computeIfAbsent(b.getId(), k -> b.position());
                    if (b.name.startsWith("tour")) tourMoved = Math.max(tourMoved, s0.distanceTo(b.position()));
                }
                if (en instanceof NpcEntity n && n.contractId.equals("kooistra") && n.getVehicle() instanceof recrafted.boat.CanalBoat) kooAboard = true;
                if (ticks % 100 == 0 && en instanceof NpcEntity n && n.contractId.equals("kooistra")) {
                    LOG.info("SELFTEST trace kooistra at {} route #{} state {} anim {} vehicle {}", n.blockPosition().toShortString(), n.routeIndex(),
                            n.getState(), n.getAnim(), n.getVehicle());
                }
                if (ticks % 100 == 0 && en instanceof recrafted.boat.CanalBoat b && b.name.equals("zwaluw")) {
                    LOG.info("SELFTEST trace zwaluw at {} moored {}", b.blockPosition().toShortString(), b.isMoored(""));
                }
            }
            if (ticks > RUN_TICKS - 100 && ticks <= RUN_TICKS) recrafted.boat.Waterways.request(level, "drawbridge");
            if (ticks == RUN_TICKS - 200) {           // a clog dropped on a tour boat's deck should ride along
                for (Entity en : level.getAllEntities()) if (en instanceof recrafted.boat.CanalBoat b && b.name.equals("tour1")) deckBoat = b;
                if (deckBoat != null) {
                    deckProp = new PropEntity(level, deckBoat.getX() + 0.5, deckBoat.getBoundingBox().maxY + 0.3, deckBoat.getZ(),
                            new net.minecraft.world.item.ItemStack(ModRegistry.prop(recrafted.prop.PropType.CLOG)));
                    level.addFreshEntity(deckProp);
                }
            }
            if (ticks == RUN_TICKS) {
                phaseOne = amsterdam(level);
                return;
            }
            if (ticks == RUN_TICKS + 140) {
                MissionState st = MissionState.get(level);
                boolean ok = phaseOne & check(st.done.contains("kill_kooistra"), "Kooistra drowns in the canal");
                ok &= check(stoveVictim != null && stoveVictim.isDead(), "turpentine stove flares up on the cook");
                LOG.info(ok ? "SELFTEST PASS" : "SELFTEST FAIL");
                server.halt(false);
            }
            if (ticks >= RUN_TICKS) return;
        }
        if (ticks == RUN_TICKS) {
            Mission m = Mission.corvara();
            MissionState st = MissionState.get(level);
            int coreCount = 0;
            BlockPos core = null;
            for (BlockPos p : BlockPos.betweenClosed(200, 38, 100, 260, 50, 135)) {
                if (level.getBlockState(p).is(ModRegistry.PATHOGEN_CORE.get())) { coreCount++; core = p.immutable(); }
            }
            LOG.info("SELFTEST core blocks found: {} at {}", coreCount, core);
            for (Map.Entry<String, Integer> en : NpcEntity.UNSTICK_LOG.entrySet()) {
                LOG.info("SELFTEST unstick x{}: {}", en.getValue(), en.getKey());
            }
            // exercise objectives
            for (Entity en : level.getAllEntities()) {
                if (en instanceof NpcEntity n && n.isTarget()) n.kill(null, true);
            }
            if (core != null) MissionManager.smashCoreHeadless(level, core);
            LOG.info("SELFTEST objectives done: {} of {}", st.done.size(), m.objectives.size() - 1);
            boolean ok = st.pendingNpcs.isEmpty() && coreCount == 1 && st.done.size() == m.objectives.size() - 1;
            LOG.info(ok ? "SELFTEST PASS" : "SELFTEST FAIL");
            server.halt(false);
        }
    }

    private static ServerLevel level(MinecraftServer server) {
        Mission m = Mission.byId(MISSION);
        return m == null ? null : server.getLevel(m.dimension);
    }

    private static boolean check(boolean cond, String what) {
        LOG.info("SELFTEST {} {}", cond ? "ok  " : "FAIL", what);
        return cond;
    }

    @org.jetbrains.annotations.Nullable
    private static NpcEntity npc(ServerLevel level, String id) {
        for (Entity en : level.getAllEntities()) if (en instanceof NpcEntity n && n.contractId.equals(id)) return n;
        return null;
    }

    private static BlockPos find(ServerLevel level, net.minecraft.world.level.block.Block b, BlockPos from, BlockPos to) {
        for (BlockPos p : BlockPos.betweenClosed(from, to)) if (level.getBlockState(p).is(b)) return p.immutable();
        return null;
    }

    /** Oil & Water: the hidden target, the clue, both rigged loads and the ledger prop. */
    private static boolean amsterdam(ServerLevel level) {
        Mission m = Mission.byId("amsterdam");
        MissionState st = MissionState.get(level);
        boolean ok = check(st.pendingNpcs.isEmpty(), "all " + m.npcs.size() + " NPCs spawned");
        for (Map.Entry<String, Integer> en : NpcEntity.UNSTICK_LOG.entrySet()) LOG.info("SELFTEST unstick x{}: {}", en.getValue(), en.getKey());
        int wet = 0;
        for (Entity en : level.getAllEntities()) {
            if (en instanceof NpcEntity n && n.isInWater() && !n.isPassenger() && !n.isDown()) {
                wet++;
                LOG.info("SELFTEST in the water: {} at {}", n.getName().getString(), n.blockPosition().toShortString());
            }
        }
        ok &= check(wet == 0, wet + " NPCs in the water");
        boolean ledger = false;
        for (Entity en : level.getAllEntities()) {
            if (en instanceof PropEntity pe && pe.getItem().is(ModRegistry.prop(recrafted.prop.PropType.LEDGER))) ledger = true;
        }
        ok &= check(ledger, "ledger prop in the vault");
        NpcEntity meester = npc(level, "meester"), ost = npc(level, "ostendorp"), koo = npc(level, "kooistra");
        ok &= check(meester != null && ost != null && koo != null, "three targets present");
        if (meester == null || ost == null || koo == null) return false;
        ok &= check(meester.hiddenTarget && !meester.isTarget() && meester.isLefty(), "De Meester hidden and left-handed");
        ok &= check(st.clockMinute >= 16, "clock at " + MissionManager.clockText(m, st.clockMinute));
        ok &= check(ost.scheduleStage == 0 && ost.getRoute().points.get(0).z > 248, "Ostendorp on her sale route (stage " + ost.scheduleStage + ")");
        BlockPos book = find(level, ModRegistry.WAGE_BOOK.get(), new BlockPos(180, 60, 130), new BlockPos(215, 90, 175));
        ok &= check(book != null, "wage book at " + book);
        if (book != null) MissionManager.readClue(level, null, book);
        ok &= check(st.identified.contains("meester") && meester.isTarget(), "wage book identifies De Meester");
        // the chandelier: Ostendorp at the lectern, somebody lets go of the rope on the balcony
        BlockPos hw = find(level, ModRegistry.WINCH.get(), new BlockPos(60, 60, 222), new BlockPos(92, 80, 252));
        ok &= check(hw != null, "saleroom winch at " + hw);
        BlockPos chand = find(level, ModRegistry.CHANDELIER.get(), new BlockPos(70, 66, 245), new BlockPos(80, 74, 252));
        ok &= check(chand != null, "chandelier at " + chand);
        if (hw != null && chand != null) {
            ost.getNavigation().stop();
            ost.teleportTo(chand.getX() + .5, 65.5, chand.getZ() + .5);
            MissionManager.dropLoad(level, null, hw);
        }
        ok &= check(st.done.contains("kill_ostendorp"), "chandelier kills Ostendorp");
        // the hoist crate: De Meester on the quay below
        BlockPos sw = find(level, ModRegistry.WINCH.get(), new BlockPos(148, 70, 220), new BlockPos(160, 100, 240));
        ok &= check(sw != null, "studio winch at " + sw);
        BlockPos crate = null;
        if (sw != null) {
            for (BlockPos p : BlockPos.betweenClosed(sw.offset(-12, -12, -12), sw.offset(12, 12, 12))) {
                if (level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.BARREL)
                        && level.getBlockState(p.above()).is(net.minecraft.world.level.block.Blocks.CHAIN)) { crate = p.immutable(); break; }
            }
        }
        ok &= check(crate != null, "hoist crate at " + crate);
        if (crate != null) {
            meester.getNavigation().stop();
            meester.teleportTo(crate.getX() + .5, 64, crate.getZ() + .5);
            MissionManager.dropLoad(level, null, sw);
        }
        ok &= check(st.done.contains("kill_meester"), "hoist crate kills De Meester");
        // the metal detector at the front door: a knife sets it off, empty pockets don't
        BlockPos gate = find(level, ModRegistry.METAL_DETECTOR.get(), new BlockPos(60, 60, 222), new BlockPos(92, 70, 230));
        ok &= check(gate != null, "metal detector at " + gate);
        if (gate != null) {
            net.minecraft.server.level.ServerPlayer armed = net.minecraftforge.common.util.FakePlayerFactory.get(level,
                    new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "selftest_armed"));
            net.minecraft.server.level.ServerPlayer clean = net.minecraftforge.common.util.FakePlayerFactory.get(level,
                    new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "selftest_clean"));
            for (var fp : List.of(armed, clean)) fp.moveTo(gate.getX() + .5, gate.getY(), gate.getZ() + .5, 180, 0);
            armed.getInventory().add(new net.minecraft.world.item.ItemStack(ModRegistry.prop(recrafted.prop.PropType.KITCHEN_KNIFE)));
            ok &= check(MissionManager.metalDetector(level, armed, gate), "knife sets off the gate");
            ok &= check(!MissionManager.metalDetector(level, clean, gate), "empty pockets pass");
        }
        // the Amsterdam guns reach their roles (when TACZ and the gun pack are installed)
        if (recrafted.compat.Guns.loaded()) {
            String police = "", deck = "";
            for (Entity en : level.getAllEntities()) {
                if (en instanceof NpcEntity n && n.getRole() == recrafted.npc.NpcRole.POLICE && police.isEmpty() && n.getSidearm().hasTag())
                    police = n.getSidearm().getTag().getString("GunId");
                if (en instanceof NpcEntity n && n.getRole() == recrafted.npc.NpcRole.DECKHAND && deck.isEmpty() && n.getSidearm().hasTag())
                    deck = n.getSidearm().getTag().getString("GunId");
            }
            ok &= check(police.equals("recrafted:reiger") && deck.equals("recrafted:snoek"), "police carry " + police + ", deckhands " + deck);
        }
        if (deckBoat != null && deckProp != null) {
            double off = Math.hypot(deckProp.getX() - deckBoat.getX(), deckProp.getZ() - deckBoat.getZ());
            boolean onDeck = Math.abs(deckProp.getY() - deckBoat.getBoundingBox().maxY) < 0.3;
            ok &= check(!deckProp.isRemoved() && onDeck && off < 3, String.format("a clog on tour1's deck rides along (%.1f from centre, y %.2f vs deck %.2f)",
                    off, deckProp.getY(), deckBoat.getBoundingBox().maxY));
        }
        // the boats
        List<recrafted.boat.CanalBoat> boats = new ArrayList<>();
        for (Entity en : level.getAllEntities()) if (en instanceof recrafted.boat.CanalBoat b) boats.add(b);
        ok &= check(boats.size() == m.boats.size(), boats.size() + " of " + m.boats.size() + " boats afloat");
        for (recrafted.boat.CanalBoat b : boats) {
            boolean skipper = b.getPassengers().stream().anyMatch(e -> e instanceof NpcEntity n && n.getRole() == recrafted.npc.NpcRole.SKIPPER);
            ok &= check(skipper, b.name + " has its skipper aboard (" + b.getPassengers().size() + " aboard)");
        }
        ok &= check(tourMoved > 30, String.format("tour boats under way (%.0f blocks)", tourMoved));
        ok &= check(kooAboard, "Kooistra boarded the Zwaluw");
        ok &= check(recrafted.boat.Waterways.isOpen(level, "drawbridge"), "drawbridge opens for a boat");
        // props: placed, the bidder paddle opens the saleroom, the bridge key opens the lever
        int propCount = 0;
        for (Entity en : level.getAllEntities()) if (en instanceof PropEntity) propCount++;
        ok &= check(propCount >= m.props.size() - 2, propCount + " props lying about (" + m.props.size() + " placed)");
        net.minecraft.server.level.ServerPlayer bidder = net.minecraftforge.common.util.FakePlayerFactory.get(level,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "selftest_bidder"));
        bidder.moveTo(75.5, 65, 245.5, 0, 0);
        boolean outside = MissionManager.violatedZone(bidder) != null;
        bidder.getInventory().add(new net.minecraft.world.item.ItemStack(ModRegistry.prop(recrafted.prop.PropType.BIDDER_PADDLE)));
        ok &= check(outside && MissionManager.violatedZone(bidder) == null, "bidder paddle lets you into the saleroom");
        BlockPos lever = find(level, ModRegistry.BRIDGE_CONTROL.get(), new BlockPos(285, 60, 214), new BlockPos(300, 70, 222));
        ok &= check(lever != null, "drawbridge lever at " + lever);
        if (lever != null) {
            boolean before = recrafted.boat.Waterways.isHeld(level, "drawbridge");
            MissionManager.bridgeControl(level, bidder, lever);
            boolean lockedOut = recrafted.boat.Waterways.isHeld(level, "drawbridge") == before;
            bidder.getInventory().add(new net.minecraft.world.item.ItemStack(ModRegistry.prop(recrafted.prop.PropType.BRIDGE_KEY)));
            MissionManager.bridgeControl(level, bidder, lever);
            boolean held = recrafted.boat.Waterways.isHeld(level, "drawbridge") != before;
            MissionManager.bridgeControl(level, bidder, lever);
            ok &= check(lockedOut && held, "the lever needs the bridge keeper's key");
        }
        // turpentine: rig the cafe kitchen stove and send the cook to it
        BlockPos stove = find(level, net.minecraft.world.level.block.Blocks.SMOKER, new BlockPos(194, 60, 140), new BlockPos(212, 70, 160));
        ok &= check(stove != null, "cafe stove at " + stove);
        if (stove != null) {
            for (Entity en : level.getAllEntities()) {
                if (en instanceof NpcEntity n && n.getName().getString().equals("Cook Dewi")) stoveVictim = n;
            }
            MissionManager.rigStove(level, null, stove);
            if (stoveVictim != null) stoveVictim.teleportTo(stove.getX() + .5, stove.getY(), stove.getZ() - .5);
        }
        // a non-swimmer in the canal: drop Kooistra off his boat into the Gildegracht
        if (koo.isPassenger()) koo.stopRiding();
        koo.teleportTo(230.5, 62.2, 204.5);
        ok &= check(!st.done.contains("ledger"), "ledger bonus still open");
        return ok;
    }
}
