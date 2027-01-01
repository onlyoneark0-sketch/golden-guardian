package com.example.guardian;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class GuardianMod implements ModInitializer {
    private static final Set<UUID> ACTIVE = new HashSet<>();
    private static final Map<String, Integer> READY_AT = new HashMap<>();
    // Cooldowns in ticks (20 = 1 second): toggle, beam, nova, lift
    private static final int[] COOLDOWN = {10, 20, 200, 100};

    private static final Map<UUID, Beam> BEAMS = new HashMap<>();
    private static final Map<UUID, Grip> GRIPS = new HashMap<>();
    private static final List<Ring> RINGS = new ArrayList<>();

    private static final class Beam {
        int age;
        final Set<UUID> struck = new HashSet<>();
    }

    private static final class Grip {
        int age;
        final Map<Mob, Boolean> mobs = new HashMap<>(); // mob -> had no gravity before
    }

    private static final class Ring {
        final ServerLevel level;
        final Vec3 center;
        final String tag;
        int age;

        Ring(ServerPlayer player) {
            this.level = player.level();
            this.center = player.position().add(0, 0.2, 0);
            this.tag = "ggnova_" + hex(player.getUUID());
        }
    }

    // Passive powers and their strength (0 = level I)
    private static final List<Holder<MobEffect>> EFFECTS = List.of(
            MobEffects.STRENGTH, MobEffects.SPEED, MobEffects.RESISTANCE, MobEffects.JUMP_BOOST,
            MobEffects.REGENERATION, MobEffects.FIRE_RESISTANCE, MobEffects.WATER_BREATHING,
            MobEffects.NIGHT_VISION, MobEffects.GLOWING);
    private static final int[] LEVELS = {9, 2, 3, 2, 3, 0, 0, 0, 0};

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.serverboundPlay().register(PowerPayload.TYPE, PowerPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(StatusPayload.TYPE, StatusPayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(PowerPayload.TYPE,
                (payload, context) -> use(context.player(), payload.power()));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            int now = server.getTickCount();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                UUID id = player.getUUID();
                boolean powered = ACTIVE.contains(id) && player.isAlive();
                if (powered) {
                    if (now % 20 == 0) sustain(player);
                    tickBeam(player);
                } else {
                    endBeam(player);
                }
                tickGrip(player, powered);
                if (now % 5 == 0 && ServerPlayNetworking.canSend(player, StatusPayload.TYPE)) {
                    ServerPlayNetworking.send(player, new StatusPayload(ACTIVE.contains(id),
                            left(id, 1, now), left(id, 2, now), left(id, 3, now),
                            GRIPS.containsKey(id)));
                }
            }
            tickRings();
        });

        // Clear any light shapes left over from a crash
        ServerLifecycleEvents.SERVER_STARTED.register(server ->
                server.getAllLevels().forEach(level -> kill(level, "ggfx")));

        // No fall damage while powered
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(ACTIVE.contains(entity.getUUID()) && source.is(DamageTypeTags.IS_FALL)));

        // Powers switch off on logout, so flight is never left behind
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> deactivate(handler.player));
    }

    private static void sustain(ServerPlayer player) {
        for (int i = 0; i < EFFECTS.size(); i++) {
            // 400 ticks, refreshed every second, so night vision never flickers
            player.addEffect(new MobEffectInstance(EFFECTS.get(i), 400, LEVELS[i], true, false));
        }
        if (!player.getAbilities().mayfly) {
            player.getAbilities().mayfly = true;
            player.onUpdateAbilities();
        }
    }

    private static void deactivate(ServerPlayer player) {
        if (!ACTIVE.remove(player.getUUID())) return;
        endBeam(player);
        release(player, false);
        EFFECTS.forEach(player::removeEffect);
        if (!player.isCreative() && !player.isSpectator()) {
            player.getAbilities().mayfly = false;
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        }
    }

    private static void use(ServerPlayer player, int power) {
        if (power < 0 || power >= COOLDOWN.length || !player.isAlive() || player.isSpectator()) return;
        if (power != 0 && !ACTIVE.contains(player.getUUID())) return;

        int now = player.level().getServer().getTickCount();
        String key = player.getUUID() + ":" + power;
        // Pressing lift again throws whatever is being held
        if (power == 3 && GRIPS.containsKey(player.getUUID())) {
            release(player, true);
            READY_AT.put(key, now + COOLDOWN[power]);
            return;
        }
        int readyAt = READY_AT.getOrDefault(key, 0);
        // The upper bound ignores stale times left over from a previously opened world
        if (now < readyAt && readyAt - now <= COOLDOWN[power]) return;
        READY_AT.put(key, now + COOLDOWN[power]);

        switch (power) {
            case 0 -> toggle(player);
            case 1 -> beam(player);
            case 2 -> nova(player);
            case 3 -> lift(player);
            default -> { }
        }
    }

    private static void toggle(ServerPlayer player) {
        if (ACTIVE.contains(player.getUUID())) {
            deactivate(player);
            player.sendSystemMessage(Component.literal("Golden power fades."));
        } else {
            ACTIVE.add(player.getUUID());
            sustain(player);
            sound(player, SoundEvents.BEACON_ACTIVATE);
            player.sendSystemMessage(Component.literal("The power of a million suns awakens!"));
        }
    }

    private static void sound(ServerPlayer player, SoundEvent event) {
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                event, SoundSource.PLAYERS, 1.0F, 1.0F);
    }

    // Only hostile mobs are targeted, so pets, villagers and players are safe
    private static List<Mob> enemies(ServerLevel level, AABB box) {
        return level.getEntitiesOfClass(Mob.class, box, mob -> mob instanceof Enemy && mob.isAlive());
    }

    private static void hit(ServerPlayer player, Mob mob, float damage) {
        ServerLevel level = player.level();
        mob.hurtServer(level, level.damageSources().playerAttack(player), damage);
    }

    private static int left(UUID id, int power, int now) {
        int ticks = READY_AT.getOrDefault(id + ":" + power, 0) - now;
        return ticks > 0 && ticks <= COOLDOWN[power] ? ticks : 0;
    }

    // Solid light shapes are item display entities, controlled with vanilla commands
    private static void run(ServerLevel level, String command) {
        var server = level.getServer();
        server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack().withLevel(level).withSuppressedOutput(), command);
    }

    private static String hex(UUID id) {
        return id.toString().replace("-", "");
    }

    private static String shape(double x, double y, double z) {
        return String.format(Locale.ROOT, "transformation:{translation:[0f,0f,0f],"
                + "left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[%.3ff,%.3ff,%.3ff]}", x, y, z);
    }

    private static void show(ServerLevel level, String tag, String item, Vec3 p, double yaw, double pitch,
            String shape) {
        run(level, String.format(Locale.ROOT, "summon minecraft:item_display %.3f %.3f %.3f "
                + "{Tags:[\"ggfx\",\"%s\"],item:{id:\"minecraft:%s\",count:1},Rotation:[%.2ff,%.2ff],"
                + "brightness:{sky:15,block:15},teleport_duration:1,%s}",
                p.x, p.y, p.z, tag, item, yaw, pitch, shape));
    }

    private static void move(ServerLevel level, String tag, Vec3 p, double yaw, double pitch, String shape) {
        run(level, String.format(Locale.ROOT, "tp @e[tag=%s] %.3f %.3f %.3f %.2f %.2f",
                tag, p.x, p.y, p.z, yaw, pitch));
        run(level, "data merge entity @e[tag=" + tag + ",limit=1] {" + shape + "}");
    }

    private static void kill(ServerLevel level, String tag) {
        run(level, "kill @e[tag=" + tag + "]");
    }

    // A glowing bar stretched between two points
    private static void line(ServerLevel level, String tag, String item, Vec3 from, Vec3 to,
            double thickness, boolean create) {
        Vec3 d = to.subtract(from);
        double length = d.length();
        if (length < 0.1) return;
        double yaw = Math.toDegrees(Math.atan2(-d.x, d.z));
        double pitch = -Math.toDegrees(Math.asin(d.y / length));
        Vec3 middle = from.add(d.scale(0.5));
        String shape = shape(thickness, thickness, length);
        if (create) show(level, tag, item, middle, yaw, pitch, shape);
        else move(level, tag, middle, yaw, pitch, shape);
    }

    private static void endBeam(ServerPlayer player) {
        if (BEAMS.remove(player.getUUID()) != null) {
            kill(player.level(), "ggcore_" + hex(player.getUUID()));
            kill(player.level(), "ggshell_" + hex(player.getUUID()));
        }
    }

    private static void beam(ServerPlayer player) {
        BEAMS.put(player.getUUID(), new Beam());
        sound(player, SoundEvents.WARDEN_SONIC_BOOM);
    }

    // The beam lasts 12 ticks, follows your aim and damages each creature once
    private static void tickBeam(ServerPlayer player) {
        Beam beam = BEAMS.get(player.getUUID());
        if (beam == null) return;
        ServerLevel level = player.level();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 end = level.clip(new ClipContext(eye, eye.add(look.scale(40)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getLocation();
        Vec3 from = eye.add(look.scale(1.2)).add(0, -0.3, 0);
        double pulse = 1 + Math.sin(beam.age * 1.5) * 0.2;
        String id = hex(player.getUUID());
        if (eye.distanceTo(end) > 1.5) {
            line(level, "ggcore_" + id, "glowstone", from, end, 0.18 * pulse, beam.age == 0);
            line(level, "ggshell_" + id, "yellow_stained_glass", from, end, 0.5 * pulse, beam.age == 0);
        }

        AABB area = new AABB(eye, end).inflate(1);
        for (Mob mob : level.getEntitiesOfClass(Mob.class, area, Mob::isAlive)) {
            if (mob instanceof TamableAnimal pet && pet.isTame()) continue;
            if (mob.getBoundingBox().inflate(0.5).clip(eye, end).isPresent()
                    && beam.struck.add(mob.getUUID())) {
                hit(player, mob, 30.0F);
            }
        }
        if (++beam.age >= 12) endBeam(player);
    }

    private static void nova(ServerPlayer player) {
        for (Mob mob : enemies(player.level(), player.getBoundingBox().inflate(12))) {
            hit(player, mob, 40.0F);
            Vec3 away = mob.position().subtract(player.position()).normalize();
            mob.push(away.x * 2, 0.8, away.z * 2);
        }
        Ring ring = new Ring(player);
        RINGS.add(ring);
        // Two flat squares at 45 degrees make an eight-pointed sunburst
        show(ring.level, ring.tag + "a", "yellow_stained_glass", ring.center, 0, 0, shape(1, 0.1, 1));
        show(ring.level, ring.tag + "b", "yellow_stained_glass", ring.center.add(0, 0.05, 0), 45, 0, shape(1, 0.1, 1));
        sound(player, SoundEvents.BEACON_ACTIVATE);
    }

    private static void tickRings() {
        RINGS.removeIf(ring -> {
            ring.age++;
            if (ring.age == 2) {
                for (String part : new String[] {"a", "b"}) {
                    run(ring.level, "data merge entity @e[tag=" + ring.tag + part + ",limit=1] "
                            + "{start_interpolation:0,interpolation_duration:10," + shape(22, 0.1, 22) + "}");
                }
            }
            if (ring.age < 14) return false;
            kill(ring.level, ring.tag + "a");
            kill(ring.level, ring.tag + "b");
            return true;
        });
    }

    private static void lift(ServerPlayer player) {
        Grip grip = new Grip();
        Vec3 look = player.getLookAngle();
        for (Mob mob : player.level().getEntitiesOfClass(Mob.class,
                player.getBoundingBox().inflate(14), Mob::isAlive)) {
            Vec3 toMob = mob.getBoundingBox().getCenter().subtract(player.getEyePosition()).normalize();
            if (toMob.dot(look) > 0.5 && grip.mobs.size() < 6) {
                grip.mobs.put(mob, mob.isNoGravity());
                mob.setNoGravity(true);
                mob.addEffect(new MobEffectInstance(MobEffects.GLOWING, 220, 0, false, false));
                String id = hex(mob.getUUID());
                show(player.level(), "ggplate_" + id, "yellow_stained_glass", mob.position(), 0, 0,
                        shape(mob.getBbWidth() * 1.8, 0.08, mob.getBbWidth() * 1.8));
                line(player.level(), "ggtether_" + id, "glowstone", player.position().add(0, 1.1, 0),
                        mob.getBoundingBox().getCenter(), 0.06, true);
            }
        }
        if (grip.mobs.isEmpty()) {
            READY_AT.remove(player.getUUID() + ":3");
            player.sendSystemMessage(Component.literal("Nothing to lift there."));
            return;
        }
        GRIPS.put(player.getUUID(), grip);
        sound(player, SoundEvents.BEACON_ACTIVATE);
    }

    // Holds creatures in front of you, with a tether and a spinning ring under each one
    private static void tickGrip(ServerPlayer player, boolean powered) {
        Grip grip = GRIPS.get(player.getUUID());
        if (grip == null) return;
        ServerLevel level = player.level();
        if (!powered || ++grip.age > 200) {
            release(player, false);
            return;
        }
        Vec3 look = player.getLookAngle();
        Vec3 anchor = player.getEyePosition().add(look.x * 6, look.y * 6 + 1, look.z * 6);
        Vec3 hand = player.position().add(0, 1.1, 0);
        int i = 0;
        for (Mob mob : grip.mobs.keySet()) {
            double spread = grip.mobs.size() == 1 ? 0 : 2;
            double slot = i++ * Math.PI * 2 / grip.mobs.size();
            if (!mob.isAlive() || mob.level() != level) continue;
            Vec3 target = anchor.add(Math.cos(slot) * spread,
                    Math.sin(grip.age * 0.15 + slot) * 0.3, Math.sin(slot) * spread);
            Vec3 move = target.subtract(mob.position()).scale(0.3);
            if (move.length() > 1.2) move = move.normalize().scale(1.2);
            setVelocity(mob, move);
            mob.resetFallDistance();

            String id = hex(mob.getUUID());
            double width = mob.getBbWidth() * 1.8;
            move(level, "ggplate_" + id, mob.position().add(0, -0.1, 0), grip.age * 12, 0,
                    shape(width, 0.08, width));
            line(level, "ggtether_" + id, "glowstone", hand, mob.getBoundingBox().getCenter(), 0.06, false);
        }
    }

    private static void setVelocity(Mob mob, Vec3 velocity) {
        Vec3 change = velocity.subtract(mob.getDeltaMovement());
        mob.push(change.x, change.y, change.z);
    }

    private static void release(ServerPlayer player, boolean thrown) {
        Grip grip = GRIPS.remove(player.getUUID());
        if (grip == null) return;
        grip.mobs.forEach((mob, noGravity) -> {
            mob.setNoGravity(noGravity);
            mob.removeEffect(MobEffects.GLOWING);
            kill(player.level(), "ggplate_" + hex(mob.getUUID()));
            kill(player.level(), "ggtether_" + hex(mob.getUUID()));
            if (thrown && mob.isAlive()) setVelocity(mob, player.getLookAngle().scale(2.5));
        });
        if (thrown) sound(player, SoundEvents.WARDEN_SONIC_BOOM);
    }
}
