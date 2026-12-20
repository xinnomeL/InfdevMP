package coop;

/** Names that moved between the June builds while retaining the same native role. */
final class JuneNativeNames {
    private static final BuildProfile BUILD = BuildProfile.CURRENT;

    private JuneNativeNames() {}

    static boolean concreteRenderer() { return BUILD == BuildProfile.INFDEV_20100627 || BUILD == BuildProfile.INFDEV_20100629; }

    static boolean extendedInventoryItems() {
        return BUILD.infdevEarlyJune() && BUILD.ordinal() >= BuildProfile.INFDEV_20100615.ordinal();
    }
    static boolean june18Layout() {
        return BUILD.infdevEarlyJune() && BUILD.ordinal() >= BuildProfile.INFDEV_20100618.ordinal();
    }
    static boolean revisedChunk() {
        return BUILD.infdevEarlyJune() && BUILD.ordinal() >= BuildProfile.INFDEV_20100617_1205.ordinal();
    }

    static String block() { return june18Layout() ? "net.minecraft.a.a.b.aa" : "net.minecraft.a.a.b.y"; }
    static String blockRegistry() { return BUILD == BuildProfile.INFDEV_20100615 ? "a" : extendedInventoryItems() ? "b" : "c"; }
    static String blockFlags() { return BUILD == BuildProfile.INFDEV_20100615 ? "b" : extendedInventoryItems() ? "c" : "d"; }
    static String material() {
        if (june18Layout()) return "ax";
        if (BUILD == BuildProfile.INFDEV_20100615) return "av";
        return extendedInventoryItems() ? "aw" : "ay";
    }
    static String item() {
        return "net.minecraft.a.b." + (june18Layout() ? "k" : extendedInventoryItems() ? "j" : "i");
    }
    static String armor() {
        return "net.minecraft.a.b." + (june18Layout() ? "n" : extendedInventoryItems() ? "m" : "l");
    }
    static String stack() {
        return "net.minecraft.a.b." + (june18Layout() ? "o" : extendedInventoryItems() ? "n" : "m");
    }
    static String armorPoints() {
        return june18Layout() ? "aB" : extendedInventoryItems() ? "aA" : "ax";
    }
    static String armorSlot() { return june18Layout() ? "aA" : extendedInventoryItems() ? "az" : "aw"; }
    static String food() {
        return "net.minecraft.a.b." + (june18Layout() ? "t" : extendedInventoryItems() ? "s" : "r");
    }
    static String foodHealing() { return june18Layout() ? "aA" : extendedInventoryItems() ? "az" : "aw"; }
    static String provider() {
        if (june18Layout()) return "z";
        switch (BUILD) {
            case INFDEV_20100616_1808: case INFDEV_20100617_1205: return "x";
            case INFDEV_20100617_1531: return "y";
            default: return "w";
        }
    }
    static String chunk() { return revisedChunk() ? "net.minecraft.a.a.e.e" : "net.minecraft.a.a.e.d"; }
    static String chunkMetadata() { return revisedChunk() ? "k" : BUILD.ordinal() >= BuildProfile.INFDEV_20100611.ordinal() ? "j" : "i"; }
    static String chunkBlockLight() { return revisedChunk() ? "m" : BUILD.ordinal() >= BuildProfile.INFDEV_20100611.ordinal() ? "l" : "k"; }
    static String lightAttenuation() {
        if (BUILD == BuildProfile.INFDEV_20100615) return "d";
        return extendedInventoryItems() ? "e" : "f";
    }
    static String lightEmission() {
        if (BUILD == BuildProfile.INFDEV_20100615) return "e";
        return extendedInventoryItems() ? "f" : "h";
    }
    static String lightQueue() {
        if (june18Layout()) return "o";
        if (revisedChunk()) return "n";
        return BUILD == BuildProfile.INFDEV_20100616_1808 ? "m" : "l";
    }
    static String skyDarkness() {
        if (revisedChunk()) return "c";
        return BUILD == BuildProfile.INFDEV_20100616_1808 ? "s" : "r";
    }
    static String blocks() {
        if (revisedChunk()) return "h";
        return BUILD == BuildProfile.INFDEV_20100607 || BUILD == BuildProfile.INFDEV_20100608 ? "f" : "g";
    }
    static String player() { return june18Layout() ? "e" : revisedChunk() ? "d" : "c"; }
    static String difficulty() { return june18Layout() ? "f" : revisedChunk() ? "e" : "d"; }
    static String random() { return june18Layout() ? "h" : revisedChunk() ? "g" : "f"; }
}
