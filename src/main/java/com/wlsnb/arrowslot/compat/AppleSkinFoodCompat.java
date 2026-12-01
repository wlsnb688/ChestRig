package com.wlsnb.arrowslot.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.lang.reflect.Method;

/**
 * Optional AppleSkin bridge. Reflection keeps AppleSkin classes out of the mod's
 * verification path, so the mod still loads when AppleSkin is absent.
 *
 * <p>AppleSkin has shipped more than one signature for the estimated health helper across
 * the versions this mod runs on. A wrong guess used to fail silently and turn every estimate
 * into {@code 0.0F}, which quietly disabled the low-health auto-eat rules. Candidate
 * signatures are therefore probed in order and the outcome is logged once.</p>
 */
public final class AppleSkinFoodCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FOOD_HELPER = "squeek.appleskin.helpers.FoodHelper";

    /** A resolved helper, or an explicit "not available" marker. */
    private record Bridge(Method healthMethod, Method foodValuesMethod) {
    }

    private static Bridge bridge;
    private static boolean resolved;

    /**
     * AppleSkin's estimated health restore for eating this food in the player's current state.
     *
     * @return the estimate in health points, or {@code 0.0F} when AppleSkin is absent, the
     * helper signature is unknown, or the call failed
     */
    public static float estimatedHealthIncrement(Player player, FoodProperties food) {
        return estimatedHealthIncrement(player, ItemStack.EMPTY, food);
    }

    /**
     * Same as {@link #estimatedHealthIncrement(Player, FoodProperties)}, but passes the food
     * stack when the resolved signature needs it so other mods' food-value modifiers apply.
     */
    public static float estimatedHealthIncrement(Player player, ItemStack stack, FoodProperties food) {
        Bridge resolvedBridge = resolve();
        if (resolvedBridge == null || player == null || food == null) {
            return 0.0F;
        }

        Method method = resolvedBridge.healthMethod();
        Class<?>[] types = method.getParameterTypes();
        Object[] args = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            Class<?> type = types[i];
            if (Player.class.isAssignableFrom(type)) {
                args[i] = player;
            } else if (ItemStack.class.isAssignableFrom(type)) {
                args[i] = stack;
            } else if (FoodProperties.class.isAssignableFrom(type)) {
                args[i] = food;
            } else if (resolvedBridge.foodValuesMethod() != null) {
                // The FoodValues-based signature needs the stack's modified values.
                args[i] = invokeFoodValues(resolvedBridge.foodValuesMethod(), stack, player);
                if (args[i] == null) {
                    return 0.0F;
                }
            } else {
                return 0.0F;
            }
        }

        try {
            Object value = method.invoke(null, args);
            return value instanceof Number number ? number.floatValue() : 0.0F;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return 0.0F;
        }
    }

    /** True when an AppleSkin estimate can be queried at all. */
    public static boolean isAvailable() {
        return resolve() != null;
    }

    private static Object invokeFoodValues(Method foodValuesMethod, ItemStack stack, Player player) {
        if (stack.isEmpty()) {
            return null;
        }
        try {
            return foodValuesMethod.invoke(null, stack, player);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static synchronized Bridge resolve() {
        if (resolved) {
            return bridge;
        }
        resolved = true;

        Class<?> helper;
        try {
            helper = Class.forName(FOOD_HELPER);
        } catch (ClassNotFoundException | LinkageError ignored) {
            // AppleSkin is simply not installed.
            return null;
        }

        // Two-argument form used by some forks: (Player, FoodProperties).
        Method twoArg = find(helper, Player.class, FoodProperties.class);
        if (twoArg != null) {
            bridge = new Bridge(twoArg, null);
            return bridge;
        }

        // Mainline AppleSkin HUD form: (ItemStack, FoodValues, Player).
        Method threeArg = find(helper, ItemStack.class, null, Player.class);
        if (threeArg != null) {
            Method foodValues = find(helper, "getModifiedFoodValues", ItemStack.class, Player.class);
            if (foodValues != null) {
                bridge = new Bridge(threeArg, foodValues);
                return bridge;
            }
            LOGGER.warn("AppleSkin food helper found but getModifiedFoodValues is missing; "
                    + "low-health auto-eat estimates stay disabled.");
            return null;
        }

        LOGGER.warn("AppleSkin is installed but no known getEstimatedHealthIncrement signature was found; "
                + "low-health auto-eat estimates stay disabled.");
        return null;
    }

    private static Method find(Class<?> owner, String name, Class<?>... types) {
        for (Method method : owner.getMethods()) {
            if (!name.equals(method.getName()) || method.getParameterCount() != types.length) {
                continue;
            }
            if (matches(method.getParameterTypes(), types)) {
                return method;
            }
        }
        return null;
    }

    private static Method find(Class<?> owner, Class<?>... types) {
        return find(owner, "getEstimatedHealthIncrement", types);
    }

    /** Matches a candidate parameter list, where a {@code null} entry accepts any non-primitive. */
    private static boolean matches(Class<?>[] actual, Class<?>[] expected) {
        for (int i = 0; i < actual.length; i++) {
            Class<?> want = expected[i];
            if (want == null) {
                if (actual[i].isPrimitive()) {
                    return false;
                }
            } else if (!want.isAssignableFrom(actual[i]) && !actual[i].isAssignableFrom(want)) {
                return false;
            }
        }
        return true;
    }
}
