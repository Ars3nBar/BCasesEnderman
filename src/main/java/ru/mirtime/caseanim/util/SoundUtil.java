package ru.mirtime.caseanim.util;

import java.lang.reflect.Field;
import org.bukkit.Sound;
import org.jetbrains.annotations.NotNull;

public final class SoundUtil {
   public static @NotNull Sound getSound(@NotNull String soundName) throws NoSuchFieldException, IllegalAccessException {
      try {
         return Sound.valueOf(soundName);
      } catch (Exception ignored) {
         Field field = Sound.class.getField(soundName);
         if (Sound.class.isAssignableFrom(field.getType())) {
            return (Sound) field.get(null);
         } else {
            throw new NoSuchFieldException("Sound not found: " + soundName);
         }
      }
   }
}
