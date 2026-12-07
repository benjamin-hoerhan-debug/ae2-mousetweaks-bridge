package local.ae2mtbridge;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.inventory.Slot;
import yalter.mousetweaks.IGuiScreenHandler;
import yalter.mousetweaks.Main;

/**
 * Decides what the mouse wheel does inside an AE2 terminal. AE2 classes are matched by name so this mod has no
 * compile-time dependency on AE2.
 *
 * <ul>
 * <li>over an ME grid item: move one item network &lt;-&gt; inventory ({@link GridWheel#handleGrid})</li>
 * <li>over an inventory slot: move one item of that slot into the network / back from it
 *     ({@link GridWheel#handleInventory})</li>
 * <li>over a crafting-grid slot: normal Mouse Tweaks behaviour</li>
 * <li>Shift/Ctrl held, or anywhere else: AE2 as usual (Ctrl+wheel scrolls the item list)</li>
 * </ul>
 */
public final class BridgeLogic {
    private static final Set<String> REPO_SLOT = Set.of("appeng.client.gui.me.common.RepoSlot");
    private static final Set<String> CRAFTING_MATRIX_SLOT = Set.of("appeng.menu.slot.CraftingMatrixSlot");
    /** Inventory-side slots that must not be used (locked / not real item slots). */
    private static final Set<String> UNUSABLE = Set.of(
            "appeng.menu.slot.DisabledSlot",
            "appeng.menu.slot.InaccessibleSlot");

    private static final Map<Class<?>, Boolean> REPO_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Boolean> MATRIX_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Boolean> UNUSABLE_CACHE = new ConcurrentHashMap<>();

    private BridgeLogic() {}

    private static boolean hierarchyHas(Class<?> c, Set<String> names) {
        for (; c != null && c != Object.class; c = c.getSuperclass()) {
            if (names.contains(c.getName())) {
                return true;
            }
        }
        return false;
    }

    static boolean isRepoSlot(Slot slot) {
        return REPO_CACHE.computeIfAbsent(slot.getClass(), c -> hierarchyHas(c, REPO_SLOT));
    }

    private static boolean isCraftingMatrixSlot(Slot slot) {
        return MATRIX_CACHE.computeIfAbsent(slot.getClass(), c -> hierarchyHas(c, CRAFTING_MATRIX_SLOT));
    }

    static boolean isUnusable(Slot slot) {
        return UNUSABLE_CACHE.computeIfAbsent(slot.getClass(), c -> hierarchyHas(c, UNUSABLE));
    }

    private static boolean keyDown(int glfwKey) {
        return InputConstants.m_84830_(Minecraft.m_91087_().m_91268_().m_85439_(), glfwKey);
    }

    private static boolean shiftOrCtrlDown() {
        return keyDown(340) || keyDown(344)    // left/right shift
                || keyDown(341) || keyDown(345); // left/right control
    }

    /**
     * @return true if the wheel event was handled (caller must consume it); false lets AE2 scroll its item list.
     */
    public static boolean tryWheel(IGuiScreenHandler base, Screen screen, double x, double y, double delta) {
        if (delta == 0 || Main.config == null || !Main.config.wheelTweak
                || base.isMouseTweaksDisabled() || base.isWheelTweakDisabled()) {
            return false;
        }
        Slot hovered = base.getSlotUnderMouse(x, y);
        if (hovered == null || shiftOrCtrlDown()) {
            return false; // Shift: AE2 roll-to-cursor, Ctrl: scroll the list
        }
        if (isRepoSlot(hovered)) {
            return GridWheel.handleGrid(base, hovered, delta);
        }
        if (isCraftingMatrixSlot(hovered)) {
            return Main.onMouseScrolled(screen, x, y, delta);
        }
        if (GridWheel.isPlayerSlot(hovered)) {
            return GridWheel.handleInventory(base, hovered, delta);
        }
        return false;
    }
}
