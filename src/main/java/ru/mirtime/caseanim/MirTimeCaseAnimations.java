package ru.mirtime.caseanim;

import dev.by1337.bc.addon.AbstractAddon;
import dev.by1337.bc.animation.AnimationRegistry;
import java.io.File;
import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.by1337.blib.util.SpacedNameKey;
import ru.mirtime.caseanim.animation.ChestAnimationListener;
import ru.mirtime.caseanim.animation.MultiChestAnimation;
import ru.mirtime.caseanim.util.SafeFunctionUtil;

public final class MirTimeCaseAnimations extends AbstractAddon {
   private ChestAnimationListener animationListener;

   @Override
   protected void onEnable() {
      File file = new File(this.getPlugin().getDataFolder(), "animations/xcommunity/chest.yml");
      this.saveResourceToFile("chest.yml", file);
      SafeFunctionUtil.loadLogger(this.getLogger());

      AnimationRegistry.INSTANCE.register("xcommunity:chest", MultiChestAnimation::new);
      AnimationRegistry.INSTANCE.register("mirtime:random", MultiChestAnimation::new);

      this.animationListener = new ChestAnimationListener();
      Bukkit.getPluginManager().registerEvents(this.animationListener, this.getPlugin());
      this.getLogger().info("MirTimeCaseAnimations enabled (RANDOM, ENDERMAN, METEOR, RISING, VORTEX)");
   }

   @Override
   protected void onDisable() {
      AnimationRegistry.INSTANCE.unregister(new SpacedNameKey("xcommunity:chest"));
      AnimationRegistry.INSTANCE.unregister(new SpacedNameKey("mirtime:random"));
      if (this.animationListener != null) {
         HandlerList.unregisterAll(this.animationListener);
      }
   }
}
