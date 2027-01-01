package com.example.guardian;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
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
    // Cooldowns in ticks (20 = 1 second): toggle, beam, nova, lift, starfall, slam, shield, sonic boom
    private static final int[] COOLDOWN = {10, 20, 200, 100, 160, 120, 400, 60};

    private static final Map<UUID, Beam> BEAMS = new HashMap<>();
    private static final Map<UUID, Grip> GRIPS = new HashMap<>();
    private static final Map<UUID, Integer> SHIELDS = new HashMap<>();
    private static final List<Star> STARS = new ArrayList<>();

    private static final class Star {
        final ServerPlayer owner;
        final ServerLevel level;
        final Vec3 target;
        int age;

        Star(ServerPlayer owner, Vec3 target) {
            this.owner = owner;
            this.level = owner.level();
            this.target = target;
        }
    }

    private static final class Beam {
        int age;
        final Set<UUID> struck = new HashSet<>();
    }

    private static final class Grip {
        int age;
        final Map<Mob, Boolean> mobs = new HashMap<>(); // mob -> had no gravity before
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
        PayloadTypeRegistry.clientboundPlay().register(FxPayload.TYPE, FxPayload.CODEC);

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
                    tickShield(player);
                    if (now % 10 == 0) fx(player.level(), FxPayload.AURA, player.getId(), player.position(), Vec3.ZERO);
                } else {
                    BEAMS.remove(id);
                    SHIELDS.remove(id);
                }
                tickGrip(player, powered);
                if (now % 5 == 0 && ServerPlayNetworking.canSend(player, StatusPayload.TYPE)) {
                    int[] wait = new int[7];
                    for (int i = 1; i < 7; i++) wait[i] = left(id, i, now);
                    ServerPlayNetworking.send(player,
                            new StatusPayload(ACTIVE.contains(id), GRIPS.containsKey(id), wait));
                }
            }
            tickStars();
        });

        // No fall damage while powered
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !SHIELDS.containsKey(entity.getUUID())
                        && !(ACTIVE.contains(entity.getUUID()) && source.is(DamageTypeTags.IS_FALL)));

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
        BEAMS.remove(player.getUUID());
        SHIELDS.remove(player.getUUID());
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
            case 4 -> starfall(player);
            case 5 -> slam(player);
            case 6 -> shield(player);
            case 7 -> boom(player);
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

    private static void fx(ServerLevel level, int kind, int entity, Vec3 from, Vec3 to) {
        FxPayload payload = new FxPayload(kind, entity, from, to);
        for (ServerPlayer viewer : level.players()) {
            if (viewer.position().distanceToSqr(from) < 128 * 128
                    && ServerPlayNetworking.canSend(viewer, FxPayload.TYPE)) {
                ServerPlayNetworking.send(viewer, payload);
            }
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
        fx(level, FxPayload.BEAM, player.getId(), eye, end);

        AABB area = new AABB(eye, end).inflate(1);
        for (Mob mob : level.getEntitiesOfClass(Mob.class, area, Mob::isAlive)) {
            if (mob instanceof TamableAnimal pet && pet.isTame()) continue;
            if (mob.getBoundingBox().inflate(0.5).clip(eye, end).isPresent()
                    && beam.struck.add(mob.getUUID())) {
                hit(player, mob, 30.0F);
            }
        }
        if (++beam.age >= 12) BEAMS.remove(player.getUUID());
    }

    private static void nova(ServerPlayer player) {
        for (Mob mob : enemies(player.level(), player.getBoundingBox().inflate(12))) {
            hit(player, mob, 40.0F);
            Vec3 away = mob.position().subtract(player.position()).normalize();
            mob.push(away.x * 2, 0.8, away.z * 2);
        }
        fx(player.level(), FxPayload.NOVA, player.getId(), player.position(), Vec3.ZERO);
        sound(player, SoundEvents.BEACON_ACTIVATE);
    }

    private static void starfall(ServerPlayer player) {
        Vec3 eye = player.getEyePosition();
        Vec3 target = player.level().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(60)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getLocation();
        STARS.add(new Star(player, target));
        fx(player.level(), FxPayload.STAR, player.getId(), target, Vec3.ZERO);
        sound(player, SoundEvents.BEACON_ACTIVATE);
    }

    private static void tickStars() {
        STARS.removeIf(star -> {
            if (++star.age < 20) return false;
            for (Mob mob : enemies(star.level, new AABB(star.target, star.target).inflate(6))) {
                mob.hurtServer(star.level, star.level.damageSources().playerAttack(star.owner), 60.0F);
            }
            star.level.playSound(null, star.target.x, star.target.y, star.target.z,
                    SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 2.0F, 1.0F);
            return true;
        });
    }

    private static void slam(ServerPlayer player) {
        for (Mob mob : enemies(player.level(), player.getBoundingBox().inflate(8))) {
            hit(player, mob, 25.0F);
            mob.push(0, 1.2, 0);
        }
        fx(player.level(), FxPayload.SLAM, player.getId(), player.position(), Vec3.ZERO);
        sound(player, SoundEvents.LIGHTNING_BOLT_THUNDER);
    }

    private static void shield(ServerPlayer player) {
        SHIELDS.put(player.getUUID(), 200);
        sound(player, SoundEvents.BEACON_ACTIVATE);
    }

    private static void tickShield(ServerPlayer player) {
        Integer time = SHIELDS.get(player.getUUID());
        if (time == null) return;
        if (time <= 0) {
            SHIELDS.remove(player.getUUID());
            return;
        }
        SHIELDS.put(player.getUUID(), time - 1);
        for (Mob mob : enemies(player.level(), player.getBoundingBox().inflate(2.5))) {
            Vec3 away = mob.position().subtract(player.position()).normalize();
            mob.push(away.x * 0.4, 0.15, away.z * 0.4);
        }
        if (time % 5 == 0) fx(player.level(), FxPayload.SHIELD, player.getId(), player.position(), Vec3.ZERO);
    }

    private static void boom(ServerPlayer player) {
        if (!player.getAbilities().flying) return;
        for (Mob mob : enemies(player.level(), player.getBoundingBox().inflate(7))) hit(player, mob, 20.0F);
        fx(player.level(), FxPayload.BOOM, player.getId(), player.position().add(0, 1, 0), player.getLookAngle());
        sound(player, SoundEvents.LIGHTNING_BOLT_THUNDER);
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

            if (grip.age % 2 == 0) {
                fx(level, FxPayload.HOLD, player.getId(), hand, mob.getBoundingBox().getCenter());
            }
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
            if (thrown && mob.isAlive()) setVelocity(mob, player.getLookAngle().scale(2.5));
        });
        if (thrown) sound(player, SoundEvents.WARDEN_SONIC_BOOM);
    }
}
