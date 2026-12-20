package coop;

import java.io.DataInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.unmapped.C_85740840;
import net.minecraft.unmapped.C_88708284;

final class InfdevContainerClient {
    private final Minecraft client;
    private int token, nextToken = 1;
    private C_85740840 screen;
    private C_88708284[][] slots;
    private Object furnaceTile;
    private C_88708284[] craftingGrid;
    private Object craftingResult;
    private C_85740840 pendingInventory;
    private Field inventoryCursor;

    InfdevContainerClient(Minecraft client) { this.client = client; }

    void open(ClassicLink link, int x, int y, int z) {
        closeIfLeaving(link, null);
        pendingInventory = null;
        token = nextToken++;
        link.openContainer(token, x, y, z);
    }

    boolean requestInventory(ClassicLink link, C_85740840 inventory) {
        if (screen == inventory) return false;
        if (pendingInventory != null) return true;
        closeIfLeaving(link, null);
        pendingInventory = inventory;
        token = nextToken++;
        link.openInventory(token);
        return true;
    }

    boolean click(ClassicLink link, Object screen, int x, int y, int button) {
        if (this.screen == null || this.screen != screen) return false;
        if (button != 0 && button != 1) return true;
        List<?> nativeSlots = (List<?>) Game.get(screen, "f_76651046");
        for (int i = 0; i < nativeSlots.size(); i++) {
            String contains = BuildProfile.CURRENT.alphaInventoryCursor() ? "m_57497755" : "m_40929230";
            if ((Boolean) Game.call(nativeSlots.get(i), contains, x, y)) {
                link.containerClick(token, i, button == 1);
                return true;
            }
        }
        int width = Game.integer(screen, "f_99871233");
        int left = (Game.integer(screen, "f_05230747") - width) / 2;
        int height = Game.integer(screen, "f_73003637");
        int top = (Game.integer(screen, "f_07021018") - height) / 2;
        if (x < left || y < top || x >= left + width || y >= top + height)
            link.containerClick(token, Wire.NO_MENU_SLOT, button == 1);
        return true;
    }

    void closeIfLeaving(ClassicLink link, Object next) {
        if (pendingInventory != null && pendingInventory != next) {
            if (link != null) link.closeContainer(token);
            pendingInventory = null;
            token = 0;
        }
        if (screen == null || screen == next) return;
        if (link != null) link.closeContainer(token);
        setCursor(null);
        if (craftingGrid != null) java.util.Arrays.fill(craftingGrid, null);
        screen = null;
        slots = null;
        furnaceTile = null;
        craftingGrid = null;
        craftingResult = null;
        token = 0;
    }

    void receive(DataInputStream data) throws IOException {
        int response = data.readInt(), kind = data.readUnsignedByte();
        if (token != response) return;
        if (kind == MenuKind.NONE.ordinal()) {
            if (screen != null) client.m_52715402(null);
            token = 0;
            pendingInventory = null;
            return;
        }
        int count = data.readUnsignedByte();
        boolean furnace = kind == MenuKind.FURNACE.ordinal();
        boolean personal = kind == MenuKind.PERSONAL.ordinal();
        if (personal || kind == MenuKind.CRAFTING.ordinal()) {
            if (count != (personal ? 9 : 10)) throw new IOException("Invalid Infdev crafting screen");
            C_88708284 cursor = InfdevClient.item(InfdevItems.readStack(data));
            if (screen == null) openCrafting(personal);
            if (craftingGrid == null) throw new IOException("Infdev workbench screen mismatch");
            Game.call(craftingResult, "m_33431716", 0, InfdevClient.item(InfdevItems.readStack(data)));
            for (int i = 0; i < craftingGrid.length; i++) {
                craftingGrid[i] = InfdevClient.item(InfdevItems.readStack(data));
            }
            if (personal) for (int i = 0; i < 4; i++) InfdevItems.readStack(data);
            if (data.available() != 0) throw new IOException("Invalid Infdev workbench contents");
            setCursor(cursor);
            return;
        }
        if (furnace && count != 3 || !furnace && (kind != MenuKind.CHEST.ordinal() || count != 27 && count != 54))
            throw new IOException("Invalid Infdev container");
        C_88708284 cursor = InfdevClient.item(InfdevItems.readStack(data));
        if (screen == null) openNative(furnace, count);
        int index = 0;
        for (C_88708284[] storage : slots) {
            int length = furnace ? 3 : 27;
            for (int i = 0; i < length; i++, index++) storage[i] = InfdevClient.item(InfdevItems.readStack(data));
        }
        if (furnace && data.available() == 6) {
            Game.put(furnaceTile, "f_12527950", (int) data.readUnsignedShort());
            Game.put(furnaceTile, "f_46600590", Math.max(1, data.readUnsignedShort()));
            Game.put(furnaceTile, "f_41914682", (int) data.readUnsignedShort());
        }
        if (index != count || data.available() != 0) throw new IOException("Invalid Infdev container contents");
        setCursor(cursor);
    }

    private void setCursor(C_88708284 stack) {
        if (!BuildProfile.CURRENT.alphaInventoryCursor()) {
            Game.put(screen, "f_33150667", stack);
            return;
        }
        Object inventory = client.f_28396371.f_29439708;
        if (inventoryCursor == null) {
            for (Field field : inventory.getClass().getDeclaredFields()) {
                if (field.getName().equals("f_34770445") && field.getType() == C_88708284.class) {
                    field.setAccessible(true);
                    inventoryCursor = field;
                    break;
                }
            }
        }
        if (inventoryCursor == null) throw new IllegalStateException("Missing Alpha inventory cursor");
        try {
            inventoryCursor.set(inventory, stack);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot display Alpha inventory cursor", failure);
        }
    }

    private void openCrafting(boolean personal) throws IOException {
        try {
            if (personal) {
                if (pendingInventory == null) throw new IOException("Unexpected Infdev inventory screen");
                screen = pendingInventory;
                pendingInventory = null;
            } else {
                Object inventory = client.f_28396371.f_29439708;
                screen = (C_85740840) Game.type(client, "C_28000924").getConstructor(inventory.getClass())
                    .newInstance(inventory);
            }
            Object grid;
            if (BuildProfile.CURRENT.alphaInventoryCursor()) {
                List<?> nativeSlots = (List<?>) Game.get(screen, "f_76651046");
                craftingResult = Game.get(nativeSlots.get(0), "f_76989145");
                grid = Game.get(nativeSlots.get(1), "f_76989145");
            } else {
                craftingResult = Game.get(screen, personal ? "f_35053885" : "f_40994695");
                grid = Game.get(screen, personal ? "f_20213854" : "f_19270482");
            }
            craftingGrid = (C_88708284[]) Game.get(grid, "f_82775355");
            client.m_52715402(screen);
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot open the original Infdev workbench", failure);
        }
    }

    private void openNative(boolean furnace, int count) throws IOException {
        try {
            Object inventory = client.f_28396371.f_29439708;
            Class<?> inventoryType = Game.type(client, "C_43616774");
            Class<?> screenType = Game.type(client, furnace ? "C_21951175" : "C_80147496");
            Object view;
            java.lang.reflect.Constructor<?> constructor;
            if (furnace) {
                Class<?> tileType = Game.type(client, "C_53504297");
                furnaceTile = tileType.getConstructor().newInstance();
                slots = new C_88708284[][] {(C_88708284[]) Game.get(furnaceTile, "f_89437479")};
                view = furnaceTile;
                constructor = java.util.Arrays.stream(screenType.getConstructors())
                        .filter(candidate -> candidate.getParameterCount() == 2
                                && candidate.getParameterTypes()[0].isInstance(inventory)
                                && candidate.getParameterTypes()[1] == tileType)
                        .findFirst().orElseThrow(NoSuchMethodException::new);
            } else {
                slots = new C_88708284[count / 27][27];
                view = java.lang.reflect.Proxy.newProxyInstance(inventoryType.getClassLoader(), new Class<?>[]{inventoryType},
                        (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "m_54518913": return count;
                                case "m_03432210": return count == 54 ? "Large chest" : "Chest";
                                case "m_48421899": return 64;
                                case "m_87969967": {
                                    int slot = (Integer) args[0];
                                    return slots[slot / 27][slot % 27];
                                }
                                case "m_38999452": return null;
                                case "hashCode": return System.identityHashCode(proxy);
                                case "equals": return proxy == args[0];
                                default: throw new UnsupportedOperationException(method.getName());
                            }
                        });
                constructor = screenType.getConstructor(inventoryType, inventoryType);
            }
            screen = (C_85740840) constructor.newInstance(inventory, view);
            client.m_52715402(screen);
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot open the original Infdev container screen", failure);
        }
    }
}
