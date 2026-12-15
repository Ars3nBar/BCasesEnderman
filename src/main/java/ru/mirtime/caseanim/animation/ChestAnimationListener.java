package ru.mirtime.caseanim.animation;

import java.util.Map;
import java.util.Set;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.by1337.blib.geom.Vec3i;
import org.jetbrains.annotations.NotNull;

public final class ChestAnimationListener implements Listener {
   @EventHandler
   public void onInteract(@NotNull PlayerInteractEvent event) {
      Map<MultiChestAnimation, Set<Vec3i>> placedChestPositions = MultiChestAnimation.PLACED_CHEST_POSITIONS;
      if (!placedChestPositions.isEmpty()) {
         Block block = event.getClickedBlock();
         if (block != null) {
            Vec3i position = new Vec3i(block);
            Player player = event.getPlayer();

            for (Map.Entry<MultiChestAnimation, Set<Vec3i>> entry : placedChestPositions.entrySet()) {
               MultiChestAnimation animation = entry.getKey();
               Set<Vec3i> positions = entry.getValue();
               if (positions.contains(position) && animation.getPlayer().equals(player)) {
                  event.setCancelled(true);
                  animation.onInteract(event);
                  return;
               }
            }

            if (placedChestPositions.values().stream().anyMatch((positions) -> positions.contains(position))) {
               event.setCancelled(true);
            }
         }
      }
   }
}
