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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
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
import org.bukkit.entity.Enderman;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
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
   private final Config config;
   private final Particle ringParticle;
   private final Particle blockOutliningParticle;
   private final Sound spawnSound;
   private final Sound endSound;
   private WorldEditor worldEditor;
   private volatile Vec3i selectedChestPosition;
   private volatile boolean waitClick;
   private volatile Enderman enderman;

   public MultiChestAnimation(@NotNull CaseBlock caseBlock, @NotNull AnimationContext context, @NotNull Runnable onEndCallback, @NotNull PrizeSelector prizeSelector, @NotNull CashedYamlContext config, @NotNull Player player) {
      super(caseBlock, context, onEndCallback, prizeSelector, config, player);
      this.winner = prizeSelector.getRandomPrize();
      this.config = config.get("settings", (yamlValue) -> yamlValue.decode(MultiChestAnimation.Config.CODEC).getOrThrow().getFirst());
      this.ringParticle = SafeFunctionUtil.getOrFallback(this.config.ringParticleName, Particle::valueOf, Particle.SOUL_FIRE_FLAME);
      this.blockOutliningParticle = SafeFunctionUtil.getOrFallback(this.config.blockOutliningParticleName, Particle::valueOf, Particle.END_ROD);
      this.spawnSound = SafeFunctionUtil.getOrFallback(this.config.spawnSoundName, SoundUtil::getSound, Sound.BLOCK_AMETHYST_BLOCK_CHIME);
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

      List<ChestParameters> chestsParameters = this.config.chestParameters;
      Location centerLoc = this.blockPos.toLocation(this.world).add(0.5, 1.0, 0.5);
      centerLoc.setDirection(this.player.getLocation().toVector().subtract(centerLoc.toVector()));

      this.spawnEndermanSync(centerLoc, chestsParameters.isEmpty() ? Material.CHEST.createBlockData() : chestsParameters.get(0).blockData());
      this.playTeleportVfx(centerLoc);
      this.sleep(220L);

      for (ChestParameters chest : chestsParameters) {
         Vec3i position = this.blockPos.add(chest.offset());
         Location chestCenter = position.toLocation(this.world).add(0.5, 0.0, 0.5);

         Vector dir = chestCenter.toVector().subtract(centerLoc.toVector()).setY(0);
         dir = dir.lengthSquared() > 0.01 ? dir.normalize() : new Vector(0, 0, 1);

         Location standLoc = chestCenter.clone().subtract(dir.clone().multiply(0.95));
         standLoc.setDirection(dir);

         this.teleportEndermanSync(standLoc, chest.blockData());
         this.playTeleportVfx(standLoc);
         this.sleep(Math.max(80L, this.config.spawnDelay / 2));

         this.swingEndermanSync();
         this.worldEditor.setType(position, chest.blockData());
         Set<Vec3i> positions = PLACED_CHEST_POSITIONS.getOrDefault(this, new HashSet<>());
         positions.add(position);
         PLACED_CHEST_POSITIONS.put(this, positions);

         this.playSound(position.toVec3d().add(0.5, 0.5, 0.5), this.spawnSound, 0.9F, 1.15F);
         this.world.spawnParticle(Particle.REVERSE_PORTAL, chestCenter.clone().add(0, 0.5, 0), 25, 0.35, 0.35, 0.35, 0.05);
         this.sleep(Math.max(80L, this.config.spawnDelay / 2));
      }

      this.teleportEndermanSync(centerLoc, null);
      this.playTeleportVfx(centerLoc);
      this.sleep(160L);
      this.removeEndermanWithFlash();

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
   private void spawnEndermanSync(@NotNull Location loc, @NotNull BlockData carriedBlock) {
      CompletableFuture<Void> future = new CompletableFuture<>();
      this.sync(() -> {
         try {
            Enderman entity = (Enderman) this.world.spawnEntity(loc, EntityType.ENDERMAN);
            entity.setAI(false);
            entity.setSilent(true);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setCollidable(false);
            entity.setPersistent(false);
            entity.setRemoveWhenFarAway(false);
            entity.setCarriedBlock(carriedBlock);
            this.enderman = entity;
         } finally {
            future.complete(null);
         }
      }).start();
      future.join();
   }

   private void teleportEndermanSync(@NotNull Location loc, BlockData carriedBlock) {
      this.sync(() -> {
         if (this.enderman != null && !this.enderman.isDead()) {
            this.enderman.teleport(loc);
            this.enderman.setCarriedBlock(carriedBlock);
         }
      }).start();
   }

   private void swingEndermanSync() {
      this.sync(() -> {
         if (this.enderman != null && !this.enderman.isDead()) {
            this.enderman.swingMainHand();
         }
      }).start();
   }

   private void removeEndermanWithFlash() {
      this.sync(() -> {
         if (this.enderman != null && !this.enderman.isDead()) {
            Location flash = this.enderman.getLocation().add(0, 1.3, 0);
            this.world.playSound(flash, Sound.ENTITY_ENDERMAN_TELEPORT, 1.2F, 0.85F);
            this.world.spawnParticle(Particle.PORTAL, flash, 70, 0.5, 0.9, 0.5, 0.15);
            this.world.spawnParticle(Particle.REVERSE_PORTAL, flash, 35, 0.4, 0.7, 0.4, 0.08);
            this.enderman.remove();
            this.enderman = null;
         }
      }).start();
   }

   private void playTeleportVfx(@NotNull Location loc) {
      Location center = loc.clone().add(0, 1.2, 0);
      this.world.playSound(center, Sound.ENTITY_ENDERMAN_TELEPORT, 0.85F, 1.1F);
      this.world.spawnParticle(Particle.PORTAL, center, 35, 0.45, 0.85, 0.45, 0.12);
   }

   @Override
   protected void onEnd() {
      if (this.enderman != null) {
         this.sync(() -> {
            if (this.enderman != null && !this.enderman.isDead()) {
               this.enderman.remove();
            }
            this.enderman = null;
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
