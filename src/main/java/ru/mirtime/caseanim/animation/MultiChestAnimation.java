package ru.mirtime.caseanim.animation;

import blib.com.mojang.serialization.Codec;
import blib.com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.by1337.bc.CaseBlock;
import dev.by1337.bc.animation.AbstractAnimation;
import dev.by1337.bc.animation.AnimationContext;
import dev.by1337.bc.prize.Prize;
import dev.by1337.bc.prize.PrizeSelector;
import dev.by1337.bc.task.AsyncTask;
import dev.by1337.bc.world.WorldEditor;
import dev.by1337.bc.yaml.CashedYamlContext;
import dev.by1337.virtualentity.api.virtual.VirtualEntity;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import org.bukkit.Effect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Lidded;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.by1337.blib.geom.Vec3d;
import org.by1337.blib.geom.Vec3i;
import org.jetbrains.annotations.NotNull;
import ru.mirtime.caseanim.serialization.ChestParameters;
import ru.mirtime.caseanim.util.SafeFunctionUtil;
import ru.mirtime.caseanim.util.SoundUtil;
import ru.mirtime.caseanim.util.XParticleUtil;

public final class MultiChestAnimation extends AbstractAnimation {
   static final Map<MultiChestAnimation, Set<Vec3i>> PLACED_CHEST_POSITIONS = new HashMap<>();
   private final Prize winner;
   private final ModeConfig modeConfig;
   private final Config config;
   private final Particle ringParticle;
   private final Particle blockOutliningParticle;
   private final Sound spawnSound;
   private final Sound endSound;
   private WorldEditor worldEditor;
   private volatile Vec3i selectedChestPosition;
   private volatile boolean waitClick;
   private volatile Entity activeEntity;

   public MultiChestAnimation(@NotNull CaseBlock caseBlock, @NotNull AnimationContext context, @NotNull Runnable onEndCallback, @NotNull PrizeSelector prizeSelector, @NotNull CashedYamlContext config, @NotNull Player player) {
      super(caseBlock, context, onEndCallback, prizeSelector, config, player);
      this.winner = prizeSelector.getRandomPrize();
      this.modeConfig = config.get("settings", (yamlValue) -> yamlValue.decode(MultiChestAnimation.ModeConfig.CODEC).getOrThrow().getFirst());
      this.config = config.get("settings", (yamlValue) -> yamlValue.decode(MultiChestAnimation.Config.CODEC).getOrThrow().getFirst());
      this.ringParticle = SafeFunctionUtil.getOrFallback(this.config.ringParticleName, Particle::valueOf, Particle.SOUL_FIRE_FLAME);
      this.blockOutliningParticle = SafeFunctionUtil.getOrFallback(this.config.blockOutliningParticleName, Particle::valueOf, Particle.SOUL_FIRE_FLAME);
      this.spawnSound = SafeFunctionUtil.getOrFallback(this.config.spawnSoundName, SoundUtil::getSound, Sound.BLOCK_BEACON_ACTIVATE);
      this.endSound = SafeFunctionUtil.getOrFallback(this.config.endSoundName, SoundUtil::getSound, Sound.BLOCK_BEACON_DEACTIVATE);
      this.waitClick = false;
   }

   @Override
   protected void onStart() {
      this.caseBlock.hideHologram();
      this.worldEditor = new WorldEditor(this.world);
   }

   @Override
   protected void animate() throws InterruptedException {
      if (this.config.shouldSpawnRing) {
         (new AsyncTask() {
            final Vec3d position = MultiChestAnimation.this.blockPos.toVec3d().add(MultiChestAnimation.this.config.ringOffset);
            final double radius = MultiChestAnimation.this.config.ringRadius;
            final double step = MultiChestAnimation.this.config.ringStep;

            @Override
            public void run() {
               XParticleUtil.spawnRing(this.position, MultiChestAnimation.this, MultiChestAnimation.this.ringParticle, this.radius, this.step);
            }
         }).timer().delay(6L).start(this);
      }

      String selectedMode = this.resolveMode();
      List<ChestParameters> chestsParameters = this.config.chestParameters;

      switch (selectedMode) {
         case "METEOR" -> this.playMeteorSequence(chestsParameters);
         case "RISING" -> this.playRisingSequence(chestsParameters);
         case "VORTEX" -> this.playVortexSequence(chestsParameters);
         default -> this.playEndermanSequence(chestsParameters);
      }

      this.sendTitle("", this.config.subtitle, 5, 30, 10);
      this.waitClick = true;
      this.waitUpdate(this.config.clickWait);
      if (this.selectedChestPosition == null && PLACED_CHEST_POSITIONS.containsKey(this)) {
         this.selectedChestPosition = PLACED_CHEST_POSITIONS.get(this).iterator().next();
      }

      if (this.selectedChestPosition != null) {
         this.openChest(this.selectedChestPosition);
         this.trackEntity(this.winner.createVirtualItem(this.selectedChestPosition.toVec3d().add(0.5, 0.75, 0.5)));
         if (this.config.shouldSpawnBlockOutlining) {
            (new AsyncTask() {
               final Vec3d position = MultiChestAnimation.this.selectedChestPosition.toVec3d().add(0.5, 0.0, 0.5);
               final double step = MultiChestAnimation.this.config.blockOutliningStep;

               @Override
               public void run() {
                  XParticleUtil.spawnBlockOutlining(this.position, MultiChestAnimation.this, MultiChestAnimation.this.blockOutliningParticle, this.step);
               }
            }).timer().delay(6L).start(this);
         }
      }

      this.sleep(this.config.idle);
      chestsParameters.stream()
         .map((chestParametersx) -> this.blockPos.add(chestParametersx.offset()))
         .filter((positionx) -> !positionx.equals(this.selectedChestPosition))
         .forEach((positionx) -> {
            Prize randomPrize = this.prizeSelector.getRandomPrize();
            this.openChest(positionx);
            this.trackEntity(randomPrize.createVirtualItem(positionx.toVec3d().add(0.5, 0.75, 0.5)));
         });
      this.sleep(this.config.beforeEnd);
   }
   private String resolveMode() {
      String raw = this.modeConfig.mode.toUpperCase(Locale.ROOT).trim();
      if ("RANDOM".equals(raw)) {
         List<String> pool = this.modeConfig.randomPool;
         if (pool == null || pool.isEmpty()) {
            pool = List.of("ENDERMAN", "METEOR", "RISING", "VORTEX");
         }
         return pool.get(ThreadLocalRandom.current().nextInt(pool.size())).toUpperCase(Locale.ROOT).trim();
      }
      return raw;
   }

   // СЦЕНАРИЙ 1: ЭНДЕРМЕН РАССТАВЛЯЕТ СУНДУКИ И ИСЧЕЗАЕТ
   private void playEndermanSequence(List<ChestParameters> chests) throws InterruptedException {
      Location centerLoc = this.blockPos.toLocation(this.world).add(0.5, 1.0, 0.5);
      centerLoc.setDirection(this.player.getLocation().toVector().subtract(centerLoc.toVector()));

      CompletableFuture<Void> spawnFuture = new CompletableFuture<>();
      this.sync(() -> {
         try {
            Enderman entity = (Enderman) this.world.spawnEntity(centerLoc, EntityType.ENDERMAN);
            entity.setAI(false);
            entity.setSilent(true);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setCollidable(false);
            entity.setPersistent(false);
            entity.setRemoveWhenFarAway(false);
            if (!chests.isEmpty()) {
               entity.setCarriedBlock(chests.get(0).blockData());
            }
            this.activeEntity = entity;
         } finally {
            spawnFuture.complete(null);
         }
      }).start();
      spawnFuture.join();

      this.playEndermanTeleportVfx(centerLoc);
      this.sleep(220L);

      for (ChestParameters chest : chests) {
         Vec3i pos = this.blockPos.add(chest.offset());
         Location chestCenter = pos.toLocation(this.world).add(0.5, 0.0, 0.5);

         Vector dir = chestCenter.toVector().subtract(centerLoc.toVector()).setY(0);
         dir = dir.lengthSquared() > 0.01 ? dir.normalize() : new Vector(0, 0, 1);

         Location standLoc = chestCenter.clone().subtract(dir.clone().multiply(0.95));
         standLoc.setDirection(dir);

         this.sync(() -> {
            if (this.activeEntity instanceof Enderman enderman && !enderman.isDead()) {
               enderman.teleport(standLoc);
               enderman.setCarriedBlock(chest.blockData());
            }
         }).start();
         this.playEndermanTeleportVfx(standLoc);
         this.sleep(Math.max(80L, this.config.spawnDelay / 2));

         this.sync(() -> {
            if (this.activeEntity instanceof Enderman enderman && !enderman.isDead()) {
               enderman.swingMainHand();
            }
         }).start();

         this.placeChestBlock(pos, chest.blockData(), 1.15F);
         this.world.spawnParticle(Particle.REVERSE_PORTAL, chestCenter.clone().add(0, 0.5, 0), 25, 0.35, 0.35, 0.35, 0.05);
         this.sleep(Math.max(80L, this.config.spawnDelay / 2));
      }

      this.sync(() -> {
         if (this.activeEntity instanceof Enderman enderman && !enderman.isDead()) {
            enderman.teleport(centerLoc);
            enderman.setCarriedBlock(null);
         }
      }).start();
      this.playEndermanTeleportVfx(centerLoc);
      this.sleep(160L);

      this.sync(() -> {
         if (this.activeEntity != null && !this.activeEntity.isDead()) {
            Location flash = this.activeEntity.getLocation().add(0, 1.3, 0);
            this.world.playSound(flash, Sound.ENTITY_ENDERMAN_TELEPORT, 1.2F, 0.85F);
            this.world.spawnParticle(Particle.PORTAL, flash, 70, 0.5, 0.9, 0.5, 0.15);
            this.world.spawnParticle(Particle.REVERSE_PORTAL, flash, 35, 0.4, 0.7, 0.4, 0.08);
            this.activeEntity.remove();
            this.activeEntity = null;
         }
      }).start();
   }

   private void playEndermanTeleportVfx(Location loc) {
      Location center = loc.clone().add(0, 1.2, 0);
      this.world.playSound(center, Sound.ENTITY_ENDERMAN_TELEPORT, 0.85F, 1.1F);
      this.world.spawnParticle(Particle.PORTAL, center, 35, 0.45, 0.85, 0.45, 0.12);
   }

   // СЦЕНАРИЙ 2: МЕТЕОРИТНЫЙ ДОЖДЬ
   private void playMeteorSequence(List<ChestParameters> chests) throws InterruptedException {
      for (ChestParameters chest : chests) {
         Vec3i pos = this.blockPos.add(chest.offset());
         Location target = pos.toLocation(this.world).add(0.5, 0.5, 0.5);
         Location start = target.clone().add(
            ThreadLocalRandom.current().nextDouble(-2.5, 2.5),
            6.5,
            ThreadLocalRandom.current().nextDouble(-2.5, 2.5)
         );

         this.world.playSound(start, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.7F, 0.8F);
         int steps = 6;
         for (int i = 1; i <= steps; i++) {
            double progress = (double) i / steps;
            Location point = start.clone().add(target.toVector().subtract(start.toVector()).multiply(progress));
            this.world.spawnParticle(Particle.SOUL_FIRE_FLAME, point, 10, 0.12, 0.12, 0.12, 0.02);
            this.world.spawnParticle(Particle.CLOUD, point, 4, 0.1, 0.1, 0.1, 0.01);
            this.sleep(25L);
         }

         this.placeChestBlock(pos, chest.blockData(), 0.9F);
         this.world.playSound(target, Sound.ENTITY_GENERIC_EXPLODE, 0.45F, 1.4F);
         this.world.spawnParticle(Particle.SOUL_FIRE_FLAME, target, 30, 0.4, 0.25, 0.4, 0.08);
         this.world.spawnParticle(Particle.FLASH, target, 1);
         this.sleep(Math.max(60L, this.config.spawnDelay - 150L));
      }
   }
   // СЦЕНАРИЙ 3: ПОДЪЁМ ИЗ-ПОД ЗЕМЛИ
   private void playRisingSequence(List<ChestParameters> chests) throws InterruptedException {
      for (ChestParameters chest : chests) {
         Vec3i pos = this.blockPos.add(chest.offset());
         Location baseLoc = pos.toLocation(this.world).add(0.5, -1.2, 0.5);
         Material iconMat = chest.blockData().getMaterial();

         CompletableFuture<Void> future = new CompletableFuture<>();
         this.sync(() -> {
            try {
               ArmorStand stand = (ArmorStand) this.world.spawnEntity(baseLoc, EntityType.ARMOR_STAND);
               stand.setInvisible(true);
               stand.setGravity(false);
               stand.setMarker(true);
               stand.setSmall(false);
               stand.getEquipment().setHelmet(new ItemStack(iconMat));
               stand.setItem(EquipmentSlot.HEAD, new ItemStack(iconMat));
               this.activeEntity = stand;
            } finally {
               future.complete(null);
            }
         }).start();
         future.join();

         int frames = 6;
         for (int i = 1; i <= frames; i++) {
            double yOffset = -1.2 + (0.65 * i / frames);
            Location frameLoc = pos.toLocation(this.world).add(0.5, yOffset, 0.5);
            this.sync(() -> {
               if (this.activeEntity != null && !this.activeEntity.isDead()) {
                  this.activeEntity.teleport(frameLoc);
               }
            }).start();
            this.world.spawnParticle(Particle.ENCHANT, frameLoc.clone().add(0, 1.2, 0), 12, 0.3, 0.2, 0.3, 0.1);
            this.sleep(30L);
         }

         this.sync(() -> {
            if (this.activeEntity != null && !this.activeEntity.isDead()) {
               this.activeEntity.remove();
               this.activeEntity = null;
            }
         }).start();

         this.placeChestBlock(pos, chest.blockData(), 1.2F);
         this.world.spawnParticle(Particle.SOUL, pos.toLocation(this.world).add(0.5, 0.8, 0.5), 14, 0.25, 0.2, 0.25, 0.03);
         this.sleep(Math.max(60L, this.config.spawnDelay - 180L));
      }
   }

   // СЦЕНАРИЙ 4: СПИРАЛЬНЫЙ ВИХРЬ
   private void playVortexSequence(List<ChestParameters> chests) throws InterruptedException {
      Location center = this.blockPos.toLocation(this.world).add(0.5, 0.5, 0.5);
      for (int idx = 0; idx < chests.size(); idx++) {
         ChestParameters chest = chests.get(idx);
         Vec3i pos = this.blockPos.add(chest.offset());
         Location target = pos.toLocation(this.world).add(0.5, 0.5, 0.5);

         for (int step = 0; step < 8; step++) {
            double angle = (idx * 0.8) + (step * 0.78);
            double radius = 0.5 + (2.5 * step / 8.0);
            double x = center.getX() + Math.cos(angle) * radius;
            double z = center.getZ() + Math.sin(angle) * radius;
            double y = center.getY() + 0.3 + Math.sin(step * 0.4) * 0.5;
            this.world.spawnParticle(Particle.END_ROD, x, y, z, 2, 0.05, 0.05, 0.05, 0.01);
            this.sleep(15L);
         }

         float pitch = 0.8F + (idx * 0.1F);
         this.placeChestBlock(pos, chest.blockData(), Math.min(2.0F, pitch));
         this.world.spawnParticle(Particle.FIREWORK, target, 18, 0.3, 0.3, 0.3, 0.06);
         this.sleep(Math.max(50L, this.config.spawnDelay - 120L));
      }
   }

   private void placeChestBlock(Vec3i position, BlockData blockData, float pitch) {
      this.worldEditor.setType(position, blockData);
      Set<Vec3i> positions = PLACED_CHEST_POSITIONS.getOrDefault(this, new HashSet<>());
      positions.add(position);
      PLACED_CHEST_POSITIONS.put(this, positions);
      this.playSound(position.toVec3d().add(0.5, 0.5, 0.5), this.spawnSound, 0.9F, pitch);
   }

   @Override
   protected void onEnd() {
      if (this.activeEntity != null) {
         this.sync(() -> {
            if (this.activeEntity != null && !this.activeEntity.isDead()) {
               this.activeEntity.remove();
            }
            this.activeEntity = null;
         }).start();
      }

      Set<Vec3i> positions = PLACED_CHEST_POSITIONS.get(this);
      if (positions != null) {
         positions.forEach((position) -> {
            Vec3d blockCenter = position.toVec3d().add(0.5, 0.5, 0.5);
            Material blockType = position.toBlock(this.world).getType();
            this.world.playEffect(position.toLocation(this.world), Effect.STEP_SOUND, blockType, 32);
            this.playSound(blockCenter, this.endSound, 1.0F, 1.0F);
            this.worldEditor.setType(position, Material.AIR);
         });
         PLACED_CHEST_POSITIONS.remove(this);
      }

      if (this.worldEditor != null) {
         this.worldEditor.close();
      }

      this.caseBlock.showHologram();
      this.caseBlock.givePrize(this.winner, this.player);
   }

   @Override
   protected void onClick(@NotNull VirtualEntity entity, @NotNull Player clicker) {
   }

   public void onInteract(@NotNull PlayerInteractEvent event) {
      Block block = event.getClickedBlock();
      if (block != null && event.getPlayer().equals(this.player)) {
         Vec3i position = new Vec3i(block);
         Set<Vec3i> positions = PLACED_CHEST_POSITIONS.get(this);
         if (positions != null && positions.contains(position)) {
            event.setCancelled(true);
            if (this.waitClick) {
               this.selectedChestPosition = position;
               this.waitClick = false;
               this.update();
            }
         }
      }
   }

   private void openChest(@NotNull Vec3i blockPos) {
      this.modifyLidded(blockPos, (block, lidded) -> {
         lidded.open();
         if (block.getType() == Material.CHEST) {
            this.playSound(Sound.BLOCK_CHEST_OPEN, 1.0F, 1.0F);
         } else {
            this.playSound(Sound.BLOCK_ENDER_CHEST_OPEN, 1.0F, 1.0F);
         }
      });
   }

   private void modifyLidded(@NotNull Vec3i blockPos, @NotNull BiConsumer<Block, Lidded> consumer) {
      this.sync(() -> {
         Block block = blockPos.toBlock(this.world);
         BlockState state = block.getState();
         if (state instanceof Lidded lidded) {
            consumer.accept(block, lidded);
            state.update();
         }
      }).start();
   }

   private static record ModeConfig(String mode, List<String> randomPool) {
      public static final Codec<ModeConfig> CODEC = RecordCodecBuilder.create((instance) -> instance.group(
         Codec.STRING.optionalFieldOf("mode", "RANDOM").forGetter(ModeConfig::mode),
         Codec.STRING.listOf().optionalFieldOf("random-pool", List.of("ENDERMAN", "METEOR", "RISING", "VORTEX")).forGetter(ModeConfig::randomPool)
      ).apply(instance, ModeConfig::new));
   }

   private static record Config(
      boolean shouldSpawnRing,
      Vec3d ringOffset,
      String ringParticleName,
      double ringRadius,
      double ringStep,
      boolean shouldSpawnBlockOutlining,
      String blockOutliningParticleName,
      double blockOutliningStep,
      String spawnSoundName,
      long spawnDelay,
      long clickWait,
      long idle,
      long beforeEnd,
      String endSoundName,
      String subtitle,
      List<ChestParameters> chestParameters
   ) {
      public static final Codec<Config> CODEC = RecordCodecBuilder.create((instance) -> instance.group(
         Codec.BOOL.fieldOf("should-spawn-ring").forGetter(Config::shouldSpawnRing),
         Vec3d.CODEC.fieldOf("ring-offset").forGetter(Config::ringOffset),
         Codec.STRING.fieldOf("ring-particle").forGetter(Config::ringParticleName),
         Codec.DOUBLE.fieldOf("ring-radius").forGetter(Config::ringRadius),
         Codec.DOUBLE.fieldOf("ring-step").forGetter(Config::ringStep),
         Codec.BOOL.fieldOf("should-spawn-block-outlining").forGetter(Config::shouldSpawnBlockOutlining),
         Codec.STRING.fieldOf("block-outlining-particle").forGetter(Config::blockOutliningParticleName),
         Codec.DOUBLE.fieldOf("block-outlining-step").forGetter(Config::blockOutliningStep),
         Codec.STRING.fieldOf("spawn-sound").forGetter(Config::spawnSoundName),
         Codec.LONG.fieldOf("spawn-delay").forGetter(Config::spawnDelay),
         Codec.LONG.fieldOf("click-wait").forGetter(Config::clickWait),
         Codec.LONG.fieldOf("idle").forGetter(Config::idle),
         Codec.LONG.fieldOf("before-end").forGetter(Config::beforeEnd),
         Codec.STRING.fieldOf("end-sound").forGetter(Config::endSoundName),
         Codec.STRING.fieldOf("subtitle").forGetter(Config::subtitle),
         ChestParameters.CODEC.listOf().fieldOf("chests").forGetter(Config::chestParameters)
      ).apply(instance, Config::new));
   }
}
