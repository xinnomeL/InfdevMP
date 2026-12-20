import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.impl.lib.mappingio.MappingReader;
import net.fabricmc.loader.impl.lib.mappingio.tree.MemoryMappingTree;
import net.fabricmc.loader.impl.lib.tinyremapper.*;

class Remap {
    public static void main(String[] args) throws Exception {
        Path input = Paths.get(args[0]), output = Paths.get(args[1]);
        Files.createDirectories(output);
        MemoryMappingTree mappings = new MemoryMappingTree();
        MappingReader.read(Paths.get(args[2]), mappings);
        TinyRemapper.Builder builder = TinyRemapper.newRemapper((level, message) -> System.out.println(level + ": " + message))
            .withMappings(TinyUtils.createMappingProvider(mappings, "official", "intermediary"));
        for (String name : new String[] {"checkPackageAccess", "fixPackageAccess"}) {
            Field field = builder.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.setBoolean(builder, true);
        }
        TinyRemapper remapper = builder.build();
        try (OutputConsumerPath files = new OutputConsumerPath.Builder(output).build()) {
            files.addNonClassFiles(input, NonClassCopyMode.FIX_META_INF, remapper);
            List<Path> libraries = new ArrayList<>();
            for (String item : System.getProperty("java.class.path").split(java.io.File.pathSeparator)) {
                Path path = Paths.get(item);
                if (!Files.isSameFile(input, path)) libraries.add(path);
            }
            remapper.readClassPathAsync(libraries.toArray(new Path[0])).join();
            remapper.readInputsAsync(null, input).join();
            remapper.apply(files);
        } finally {
            remapper.finish();
        }
    }
}

