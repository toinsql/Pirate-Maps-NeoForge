package br.com.toin.piratemaps;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("pirate_maps_corpse")
@PrefixGameTestTemplate(false)
public final class CorpseChartGameTests {
    @GameTest(template = "empty", templateNamespace = "pirate_maps_corpse")
    public static void compassWaitsForTheOwnersCorpseInteraction(GameTestHelper helper) throws ReflectiveOperationException {
        var level = helper.getLevel();
        var owner = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "CorpseOwner"), ClientInformation.createDefault());
        var visitor = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "CorpseVisitor"), ClientInformation.createDefault());
        var pos = helper.absolutePos(new BlockPos(0, 7, 0));
        owner.setPos(Vec3.atCenterOf(pos));
        visitor.setPos(Vec3.atCenterOf(pos));
        RecoveryCompass.begin(owner, pos);
        var deathType = Class.forName("de.maxhenkel.corpse.corelib.death.Death");
        var death = deathType.getMethod("fromPlayer", Player.class).invoke(null, owner);
        var corpseType = Class.forName("de.maxhenkel.corpse.entities.CorpseEntity");
        var body = (Entity) corpseType.getMethod("createFromDeath", Player.class, deathType).invoke(null, owner, death);
        helper.assertTrue(level.addFreshEntity(body), "The Corpse mod spawned the death's body");
        RecoveryCompass.issue(owner);
        var stack = owner.getInventory().getItem(0);
        PirateMaps.RECOVERY_COMPASS.get().inventoryTick(stack, level, owner, 0, true);
        helper.assertTrue(!stack.isEmpty(), "Arriving near a valid body does not dismiss the compass");
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(visitor, InteractionHand.MAIN_HAND, body));
        helper.assertTrue(!owner.getInventory().getItem(0).isEmpty(), "Another player's interaction does not finish recovery");
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(owner, InteractionHand.MAIN_HAND, body));
        helper.assertTrue(owner.getInventory().getItem(0).isEmpty(), "Interaction with the owner's body dismisses the compass");
        body.discard();
        helper.succeed();
    }
}
