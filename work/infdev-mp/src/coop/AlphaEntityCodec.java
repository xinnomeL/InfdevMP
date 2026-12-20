package coop;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** Encodes native Alpha entities as the compound entries in an AlphaSave chunk. */
final class AlphaEntityCodec {
    private final Constructor<?> compound;
    private final Method save, write, read, create;
    private final Object world;

    AlphaEntityCodec(Object world, Class<?> entity) throws ReflectiveOperationException {
        this.world = world;
        ClassLoader loader = world.getClass().getClassLoader();
        Class<?> tag = JuneNativeAliases.optionalIntermediaryClass(loader, "C_74087615");
        Class<?> io = JuneNativeAliases.optionalIntermediaryClass(loader, "C_08565163");
        Class<?> registry = JuneNativeAliases.optionalIntermediaryClass(loader, "C_72103717");
        compound = tag.getConstructor();
        save = JuneNativeAliases.intermediaryMethod(entity, "m_28732435", tag);
        write = JuneNativeAliases.intermediaryMethod(io, "m_94300398", tag, DataOutput.class);
        read = JuneNativeAliases.intermediaryMethod(io, "m_07155133", DataInput.class);
        create = JuneNativeAliases.intermediaryMethod(registry, "m_23901323", tag, world.getClass());
    }

    byte[] save(Object entity) throws IOException {
        try {
            Object tag = compound.newInstance();
            if (!Boolean.TRUE.equals(save.invoke(entity, tag))) return null;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                write.invoke(null, tag, out);
            }
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                if (in.readUnsignedByte() != 10) throw new IOException("Invalid native entity compound");
                in.readUTF();
                byte[] payload = new byte[in.available()];
                in.readFully(payload);
                return payload;
            }
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot encode native Alpha entity", failure);
        }
    }

    Object load(byte[] payload) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(payload.length + 3);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(10);
            out.writeUTF("");
            out.write(payload);
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return create.invoke(null, read.invoke(null, in), world);
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot decode native Alpha entity", failure);
        }
    }
}
