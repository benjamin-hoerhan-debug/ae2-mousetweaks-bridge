package local.ae2mtbridge;

import java.lang.reflect.Method;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import yalter.mousetweaks.IGuiScreenHandler;
import yalter.mousetweaks.Main;
import yalter.mousetweaks.MouseButton;

/**
 * Mouse wheel moves single items between the ME network and the player inventory, Mouse-Tweaks style
 * (wheel down = network -> inventory, wheel up = inventory -> network).
 *
 * The network lives on the server, so each step is done as predicted operations that the server executes in order:
 *  take: AE2 "ROLL_UP" (extract 1 onto the cursor)  + vanilla click that drops the cursor item into an inventory slot
 *  give: vanilla click that picks the stack up + AE2 "ROLL_DOWN" (insert 1 from the cursor) + vanilla click that puts it back
 * The cursor is predicted locally so the inventory updates instantly; the server result is authoritative.
 */
final class GridWheel {
    private static final int PLAYER_SLOTS = 36; // main inventory + hotbar

    private static boolean failed;
    private static Refs refs;
    private static double accumulated;

    // items we asked the server for but the client grid list may not reflect yet
    private static long pendingSerial = Long.MIN_VALUE;
    private static int pendingCount;
    private static long pendingUntil;

    private GridWheel() {}

    /** Reflection handles for AE2 (AE2 classes are not a compile dependency). */
    private static final class Refs {
        final Method getEntry, getSerial, getWhat, getStored, toStack, handleInteraction, isPowered, keyMatches, getClientRepo, getAllEntries;
        final Class<?> itemKey, menuClass;
        final Object rollUp, rollDown;

        @SuppressWarnings({"unchecked", "rawtypes"})
        Refs() throws Exception {
            Class<?> repoSlot = Class.forName("appeng.client.gui.me.common.RepoSlot");
            Class<?> entry = Class.forName("appeng.menu.me.common.GridInventoryEntry");
            Class<?> menu = Class.forName("appeng.menu.me.common.MEStorageMenu");
            Class<?> aeKey = Class.forName("appeng.api.stacks.AEKey");
            Class<?> action = Class.forName("appeng.helpers.InventoryAction");
            itemKey = Class.forName("appeng.api.stacks.AEItemKey");
            getEntry = repoSlot.getMethod("getEntry");
            getSerial = entry.getMethod("getSerial");
            getWhat = entry.getMethod("getWhat");
            getStored = entry.getMethod("getStoredAmount");
            toStack = itemKey.getMethod("toStack");
            keyMatches = itemKey.getMethod("matches", aeKey, ItemStack.class);
            menuClass = menu;
            isPowered = menu.getMethod("isPowered");
            getClientRepo = menu.getMethod("getClientRepo");
            getAllEntries = Class.forName("appeng.menu.me.common.IClientRepo").getMethod("getAllEntries");
            handleInteraction = menu.getMethod("handleInteraction", long.class, action);
            rollUp = Enum.valueOf((Class<Enum>) action, "ROLL_UP");
            rollDown = Enum.valueOf((Class<Enum>) action, "ROLL_DOWN");
        }
    }

    private static final class Ctx {
        Refs r;
        AbstractContainerMenu menu;
        int steps;       // number of items to move (after Mouse Tweaks scaling/accumulation)
        boolean give;    // true: inventory -> network, false: network -> inventory
    }

    /** Common checks; null means "not handled here, let AE2 scroll the list". */
    private static Ctx begin(double delta) throws Exception {
        if (failed) {
            return null;
        }
        if (refs == null) {
            refs = new Refs();
        }
        Minecraft mc = Minecraft.m_91087_();
        if (mc.f_91074_ == null) {
            return null;
        }
        AbstractContainerMenu menu = mc.f_91074_.f_36096_;
        if (menu == null || !refs.menuClass.isInstance(menu) || !menu.m_142621_().m_41619_()) {
            return null; // not an ME terminal menu, or the cursor is busy
        }
        Ctx c = new Ctx();
        c.r = refs;
        c.menu = menu;
        return c;
    }

    /** Same scroll scaling / accumulation as Mouse Tweaks itself; fills in c.steps (0 = none yet) and c.give. */
    private static void steps(Ctx c, double delta) {
        double scaled = Main.config.scrollItemScaling.scale(delta);
        if (accumulated != 0 && Math.signum(scaled) != Math.signum(accumulated)) {
            accumulated = 0;
        }
        accumulated += scaled;
        int steps = (int) accumulated;
        accumulated -= steps;
        boolean give = steps > 0; // wheel up: inventory -> network
        if (Main.config.wheelScrollDirection.isInverted()) {
            give = !give;
        }
        c.steps = Math.abs(steps);
        c.give = give;
    }

    private static boolean fail(Throwable t) {
        failed = true;
        System.err.println("[ae2mtbridge] ME wheel handling disabled after error: " + t);
        t.printStackTrace();
        return false;
    }

    /** Wheel over an ME grid item. @return true if consumed; false lets AE2 scroll its list. */
    static boolean handleGrid(IGuiScreenHandler base, Slot repoSlot, double delta) {
        try {
            Ctx c = begin(delta);
            if (c == null) {
                return false;
            }
            Refs r = c.r;
            Object entry = r.getEntry.invoke(repoSlot);
            if (entry == null) {
                return false; // empty virtual slot
            }
            Object what = r.getWhat.invoke(entry);
            if (!r.itemKey.isInstance(what)) {
                return false; // fluids etc.: not handled here
            }
            long serial = (Long) r.getSerial.invoke(entry);
            long stored = (Long) r.getStored.invoke(entry);
            steps(c, delta);
            if (c.steps == 0) {
                return true;
            }

            ItemStack proto = (ItemStack) r.toStack.invoke(what); // one item
            List<Slot> slots = base.getSlots();
            for (int i = 0; i < c.steps; i++) {
                if (!c.menu.m_142621_().m_41619_()) {
                    break;
                }
                if (!c.give) {
                    if (stored - pending(serial) <= 0) {
                        break;
                    }
                    Slot target = findTarget(slots, proto);
                    if (target == null) {
                        break; // inventory full
                    }
                    takeOne(c, base, serial, proto, target);
                    addPending(serial);
                } else {
                    Slot source = findSource(slots, proto);
                    if (source == null) {
                        break; // nothing of that item in the inventory
                    }
                    giveOne(c, base, source);
                }
            }
            return true;
        } catch (Throwable t) {
            return fail(t);
        }
    }

    /**
     * Wheel over an inventory slot: wheel down moves one item of that slot into the network, wheel up pulls one more
     * of the same item from the network into that slot (any item the network holds).
     */
    static boolean handleInventory(IGuiScreenHandler base, Slot slot, double delta) {
        try {
            Ctx c = begin(delta);
            if (c == null || slot.m_7993_().m_41619_()) {
                return false;
            }
            Refs r = c.r;
            if (!(Boolean) r.isPowered.invoke(c.menu)) {
                return false;
            }
            steps(c, delta);
            if (c.steps == 0) {
                return true;
            }
            c.give = !c.give; // inventory slot: wheel up = more items in the slot (pull), wheel down = fewer (push)

            for (int i = 0; i < c.steps; i++) {
                ItemStack st = slot.m_7993_();
                if (st.m_41619_() || !c.menu.m_142621_().m_41619_()) {
                    break;
                }
                if (c.give) {
                    giveOne(c, base, slot);
                } else {
                    if (st.m_41613_() >= st.m_41741_()) {
                        break; // slot is full
                    }
                    Object[] found = findVisibleEntry(c, base.getSlots(), st); // {serial, stored, key}
                    if (found == null) {
                        found = findAnyEntry(c, st); // not shown in the grid (scrolled/filtered): search the full list
                    }
                    if (found == null) {
                        break;
                    }
                    long serial = (Long) found[0];
                    if ((Long) found[1] - pending(serial) <= 0) {
                        break;
                    }
                    ItemStack proto = (ItemStack) r.toStack.invoke(found[2]);
                    takeOne(c, base, serial, proto, slot);
                    addPending(serial);
                }
            }
            return true;
        } catch (Throwable t) {
            return fail(t);
        }
    }

    /** Network -> inventory slot: predict 1 item on the cursor, ask the server to extract it, drop it into the slot. */
    private static void takeOne(Ctx c, IGuiScreenHandler base, long serial, ItemStack proto, Slot target)
            throws Exception {
        c.menu.m_142503_(proto.m_41777_());
        c.r.handleInteraction.invoke(c.menu, serial, c.r.rollUp);
        base.clickSlot(target, MouseButton.LEFT, false);
    }

    /** Inventory slot -> network: pick the stack up, insert 1 from the cursor (server), put the rest back. */
    private static void giveOne(Ctx c, IGuiScreenHandler base, Slot source) throws Exception {
        base.clickSlot(source, MouseButton.LEFT, false);
        c.menu.m_142621_().m_41774_(1);
        c.r.handleInteraction.invoke(c.menu, -1L, c.r.rollDown); // -1: insert the carried item, no grid entry needed
        base.clickSlot(source, MouseButton.LEFT, false);
    }

    /** A grid entry currently shown that matches the stack: {serial, storedAmount, key}. */
    private static Object[] findVisibleEntry(Ctx c, List<Slot> slots, ItemStack st) throws Exception {
        for (Slot s : slots) {
            if (BridgeLogic.isRepoSlot(s)) {
                Object entry = c.r.getEntry.invoke(s);
                if (entry == null) {
                    continue;
                }
                Object what = c.r.getWhat.invoke(entry);
                if (c.r.itemKey.isInstance(what) && (Boolean) c.r.keyMatches.invoke(null, what, st)) {
                    return new Object[] {c.r.getSerial.invoke(entry), c.r.getStored.invoke(entry), what};
                }
            }
        }
        return null;
    }

    /**
     * Searches AE2's complete client item list (also entries hidden by search/scroll). Only used when the item is not
     * visible in the grid, and only once per wheel step, so it stays cheap even for large networks.
     */
    private static Object[] findAnyEntry(Ctx c, ItemStack st) throws Exception {
        Object repo = c.r.getClientRepo.invoke(c.menu);
        if (repo == null) {
            return null;
        }
        for (Object entry : (java.util.Collection<?>) c.r.getAllEntries.invoke(repo)) {
            Object what = c.r.getWhat.invoke(entry);
            if (what != null && c.r.itemKey.isInstance(what) && (Boolean) c.r.keyMatches.invoke(null, what, st)
                    && (Long) c.r.getStored.invoke(entry) > 0) {
                return new Object[] {c.r.getSerial.invoke(entry), c.r.getStored.invoke(entry), what};
            }
        }
        return null;
    }

    private static boolean sameItem(ItemStack a, ItemStack b) {
        return ItemStack.m_41656_(a, b) && ItemStack.m_150942_(a, b);
    }

    /** A real slot of the player's main inventory or hotbar. */
    static boolean isPlayerSlot(Slot s) {
        return s.f_40218_ instanceof Inventory && s.f_40217_ < PLAYER_SLOTS && !BridgeLogic.isUnusable(s);
    }

    /** Partial stack of the same item first, otherwise the first empty slot. */
    private static Slot findTarget(List<Slot> slots, ItemStack proto) {
        Slot empty = null;
        for (Slot s : slots) {
            if (!isPlayerSlot(s)) {
                continue;
            }
            ItemStack st = s.m_7993_();
            if (st.m_41619_()) {
                if (empty == null) {
                    empty = s;
                }
            } else if (sameItem(st, proto) && st.m_41613_() < st.m_41741_()) {
                return s;
            }
        }
        return empty;
    }

    private static Slot findSource(List<Slot> slots, ItemStack proto) {
        for (Slot s : slots) {
            if (isPlayerSlot(s)) {
                ItemStack st = s.m_7993_();
                if (!st.m_41619_() && sameItem(st, proto)) {
                    return s;
                }
            }
        }
        return null;
    }

    private static long pending(long serial) {
        return serial == pendingSerial && System.nanoTime() < pendingUntil ? pendingCount : 0;
    }

    private static void addPending(long serial) {
        if (serial != pendingSerial || System.nanoTime() >= pendingUntil) {
            pendingSerial = serial;
            pendingCount = 0;
        }
        pendingCount++;
        pendingUntil = System.nanoTime() + 500_000_000L;
    }
}
