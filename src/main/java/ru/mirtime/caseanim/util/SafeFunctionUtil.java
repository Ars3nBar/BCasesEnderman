package ru.mirtime.caseanim.util;

import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;

public final class SafeFunctionUtil {
   private static Logger logger;

   public static void loadLogger(@NotNull Logger logger) {
      if (SafeFunctionUtil.logger == null) {
         SafeFunctionUtil.logger = logger;
      }
   }

   public static <T> @NotNull T getOrFallback(@NotNull String name, @NotNull SafeValueOf<T> function, @NotNull T fallback) {
      try {
         return function.apply(name);
      } catch (Exception exception) {
         if (logger != null) {
            logger.error("Invalid value for {}: {}", name, exception.getMessage());
         }
         return fallback;
      }
   }

   @FunctionalInterface
   public interface SafeValueOf<T> {
      T apply(@NotNull String var1) throws Exception;
   }
}
