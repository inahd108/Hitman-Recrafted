package recrafted.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.AABB;
import recrafted.boat.CanalBoat;

/** The local player on a canal boat's deck stands on it and moves with it (the client owns the player's position). */
public final class BoatCarry {
    private BoatCarry() {}

    public static void tickLocalPlayer(CanalBoat boat, AABB zone, double dx, double dz, float dyaw) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || p.isPassenger() || p.isSpectator() || p.getAbilities().flying || p.level() != boat.level()
                || !zone.intersects(p.getBoundingBox())) return;
        boat.standOn(p, dx, dz, dyaw);
    }
}
