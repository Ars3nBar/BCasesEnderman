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
import java.util.ArrayList;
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
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.util.Transformation;
import org.by1337.blib.geom.Vec3d;
import org.by1337.blib.geom.Vec3i;
import org.jetbrains.annotations.NotNull;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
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
   private final List<BlockDisplay> activeDisplays = new ArrayList<>();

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
      Location coreCenter = this.blockPos.toLocation(this.world).add(0.5, 1.8, 0.5);

      // ФАЗА 1: Двойная ДНК-спираль и зарядка ядра в центре
      int spiralSteps = 18;
      for (int i = 0; i < spiralSteps; i++) {
         double progress = (double) i / spiralSteps;
         double angle = i * 0.55;
         double radius = 1.6 * (1.0 - progress * 0.85);
         double y = coreCenter.getY() - 0.8 + progress * 1.1;

         double x1 = coreCenter.getX() + Math.cos(angle) * radius;
         double z1 = coreCenter.getZ() + Math.sin(angle) * radius;
         double x2 = coreCenter.getX() + Math.cos(angle + Math.PI) * radius;
         double z2 = coreCenter.getZ() + Math.sin(angle + Math.PI) * radius;

         this.world.spawnParticle(Particle.SOUL_FIRE_FLAME, x1, y, z1, 2, 0.02, 0.02, 0.02, 0.01);
         this.world.spawnParticle(Particle.END_ROD, x2, y, z2, 2, 0.02, 0.02, 0.02, 0.01);

         if (i % 3 == 0) {
            float pitch = 0.7F + (float) progress * 1.1F;
            this.playSound(new Vec3d(coreCenter.getX(), coreCenter.getY(), coreCenter.getZ()), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.85F, pitch);
         }
         this.sleep(45L);
      }

      // Вспышка ядра и спавн голографических BlockDisplay в центре
      this.world.spawnParticle(Particle.FLASH, coreCenter, 1);
      this.world.spawnParticle(Particle.SOUL_FIRE_FLAME, coreCenter, 45, 0.35, 0.35, 0.35, 0.12);
      this.playSound(new Vec3d(coreCenter.getX(), coreCenter.getY(), coreCenter.getZ()), Sound.BLOCK_BEACON_ACTIVATE, 1.0F, 1.35F);

      this.spawnOrbitalDisplays(coreCenter, chestsParameters);
      this.sleep(100L);
      // ФАЗА 2: Полет 8 вращающихся сундуков по дугам с увеличением масштаба
      int flightSteps = 16;
      for (int step = 1; step <= flightSteps; step++) {
         double t = (double) step / flightSteps;
         double ease = 1.0 - Math.pow(1.0 - t, 3);
         double arcHeight = Math.sin(t * Math.PI) * 1.35;
         float scale = (float) (0.35 + 0.65 * ease);
         float spinAngle = (float) ((1.0 - ease) * Math.PI * 2.0);

         final int currentStep = step;
         this.sync(() -> {
            for (int idx = 0; idx < this.activeDisplays.size() && idx < chestsParameters.size(); idx++) {
               BlockDisplay display = this.activeDisplays.get(idx);
               if (display.isDead()) continue;

               Vec3i targetBlock = this.blockPos.add(chestsParameters.get(idx).offset());
               double targetX = targetBlock.x;
               double targetY = targetBlock.y;
               double targetZ = targetBlock.z;

               double startX = coreCenter.getX() - 0.5;
               double startY = coreCenter.getY() - 0.5;
               double startZ = coreCenter.getZ() - 0.5;

               double curX = startX + (targetX - startX) * ease;
               double curY = startY + (targetY - startY) * ease + arcHeight;
               double curZ = startZ + (targetZ - startZ) * ease;

               display.teleport(new Location(this.world, curX, curY, curZ));
               display.setInterpolationDelay(0);
               display.setInterpolationDuration(2);
               display.setTransformation(new Transformation(
                  new Vector3f((1.0f - scale) * 0.5f, 0f, (1.0f - scale) * 0.5f),
                  new AxisAngle4f(spinAngle, 0f, 1f, 0f),
                  new Vector3f(scale, scale, scale),
                  new AxisAngle4f(0f, 0f, 1f, 0f)
               ));

               if (currentStep % 2 == 0) {
                  this.world.spawnParticle(Particle.END_ROD, curX + 0.5, curY + 0.4, curZ + 0.5, 1, 0.05, 0.05, 0.05, 0.01);
               }
            }
         }).start();

         this.sleep(45L);
      }

      // ФАЗА 3: Материализация настоящих сундуков и удаление дисплеев
      this.clearDisplaysSync();
      Set<Vec3i> placed = new HashSet<>();
      for (ChestParameters chest : chestsParameters) {
         Vec3i pos = this.blockPos.add(chest.offset());
         this.worldEditor.setType(pos, chest.blockData());
         placed.add(pos);
         Location loc = pos.toLocation(this.world).add(0.5, 0.5, 0.5);
         this.world.spawnParticle(Particle.SOUL_FIRE_FLAME, loc, 18, 0.3, 0.25, 0.3, 0.04);
      }
      PLACED_CHEST_POSITIONS.put(this, placed);
      this.playSound(this.blockPos.toVec3d().add(0.5, 0.5, 0.5), this.spawnSound, 1.0F, 1.1F);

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
   private void spawnOrbitalDisplays(@NotNull Location coreCenter, @NotNull List<ChestParameters> chests) {
      CompletableFuture<Void> future = new CompletableFuture<>();
      this.sync(() -> {
         try {
            Location spawnLoc = coreCenter.clone().subtract(0.5, 0.5, 0.5);
            for (ChestParameters chest : chests) {
               BlockDisplay display = (BlockDisplay) this.world.spawnEntity(spawnLoc, EntityType.BLOCK_DISPLAY);
               display.setBlock(chest.blockData());
               display.setPersistent(false);
               display.setBrightness(new Display.Brightness(15, 15));
               display.setTransformation(new Transformation(
                  new Vector3f(0.325f, 0f, 0.325f),
                  new AxisAngle4f(0f, 0f, 1f, 0f),
                  new Vector3f(0.35f, 0.35f, 0.35f),
                  new AxisAngle4f(0f, 0f, 1f, 0f)
               ));
               this.activeDisplays.add(display);
            }
         } finally {
            future.complete(null);
         }
      }).start();
      future.join();
   }

   private void clearDisplaysSync() {
      CompletableFuture<Void> future = new CompletableFuture<>();
      this.sync(() -> {
         try {
            for (BlockDisplay display : this.activeDisplays) {
               if (display != null && !display.isDead()) {
                  display.remove();
               }
            }
            this.activeDisplays.clear();
         } finally {
            future.complete(null);
         }
      }).start();
      future.join();
   }

   @Override
   protected void onEnd() {
      this.clearDisplaysSync();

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
