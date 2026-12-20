package coop;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/** Infdev retains the original 999-count starter stacks. */
final class InfdevItems {
    static boolean minecartItem(int id) {
        return id == 328 || BuildProfile.REWRITE_CART_VARIANTS && (id == 342 || id == 343);
    }

    static final int ARMOR = 4;
    static final int SLOTS = StackData.SLOTS + ARMOR;

    private InfdevItems() {}

    static boolean alphaCircuitItem(int id) {
        return id == 331 || id == 324 || id == 330 || id == 69 || id == 70 || id == 72
                || id == 75 || id == 76 || id == 77;
    }

    static boolean alphaCircuitBlock(int id) {
        return id == 55 || id == 64 || id == 69 || id == 70 || id == 71 || id == 72
                || id == 75 || id == 76 || id == 77;
    }

    static StackData readStack(DataInput input) throws IOException {
        int id = input.readShort();
        if (id == -1) return null;
        int count = input.readUnsignedShort(), metadata = input.readUnsignedShort();
        if (id < 0 || id > 511 || count < 1 || count > 999) throw new IOException("Invalid Infdev item stack");
        return new StackData(id, count, metadata);
    }

    static void writeStack(DataOutput output, StackData stack) throws IOException {
        output.writeShort(stack == null ? -1 : stack.id);
        if (stack != null) {
            output.writeShort(stack.count);
            output.writeShort(stack.metadata);
        }
    }

    static StackData[] read(DataInput input) throws IOException {
        StackData[] slots = new StackData[SLOTS];
        for (int slot = 0; slot < slots.length; slot++) {
            int id = input.readShort();
            if (id == -1) continue;
            int count = input.readUnsignedShort();
            int damage = input.readUnsignedShort();
            if (id < 0 || id > 511 || count < 1 || count > 999
                    || (slot >= StackData.SLOTS && count != 1)) throw new IOException("Invalid Infdev item stack");
            slots[slot] = new StackData(id, count, damage);
        }
        return slots;
    }

    static void write(DataOutput output, StackData[] slots) throws IOException {
        for (StackData stack : slots) {
            output.writeShort(stack == null ? -1 : stack.id);
            if (stack != null) {
                output.writeShort(stack.count);
                output.writeShort(stack.metadata);
            }
        }
    }
}
