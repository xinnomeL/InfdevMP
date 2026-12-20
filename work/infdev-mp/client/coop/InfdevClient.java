package coop;

import java.io.DataInputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.client.Minecraft;
import net.minecraft.unmapped.*;
import org.lwjgl.opengl.GL11;

public final class InfdevClient implements ClassicLink.Listener {
    public static boolean separateAlphaMultiplayerButton() { return BuildProfile.CURRENT.alphaVanillaMultiplayer(); }

    public static C_85125467 addAlphaMultiplayerRow(java.util.List<?> buttons, C_85125467 vanilla) {
        int y = Game.integer(vanilla, "f_24716782") + 24;
        for (Object button : buttons) {
            int currentY = Game.integer(button, "f_24716782");
            if (currentY >= y) Game.put(button, "f_24716782", currentY + 24);
        }
        return new C_85125467(100, Game.integer(vanilla, "f_99054304"), y, "AlphaMP");
    }
    private java.lang.reflect.Constructor<?> remotePickupEffect;
    public interface Access {
        InfdevClient infdevSession();
    }

    public static InfdevClient get(Minecraft client) {
        return ((Access) (Object) client).infdevSession();
    }

    private final Minecraft client;
    private final Map<Integer, String> names = new HashMap<>();
    private final Map<Integer, InfdevRemotePlayer> avatars = new HashMap<>();
    private final Map<Integer, Long> hurtUntil = new HashMap<>();
    private final Map<Integer, Long> deadSince = new HashMap<>();
    private final Map<Integer, StackData[]> equipment = new HashMap<>();
    private final Map<Long, Object> received = new HashMap<>();
    private final Map<Long, Integer> occupiedSections = new HashMap<>();
    private final Map<Long, Integer> emittingSections = new HashMap<>();
    private final Map<Long, Integer> pendingBlockLight = new java.util.LinkedHashMap<>();
    private boolean nether;
    private final Map<Long, Integer> pendingChunkRebuilds = new java.util.LinkedHashMap<>();
    private boolean installingChunk;
    private int lightPassDepth;
    private long lastNetherLighting;
    private final Deque<Message> messages = new ArrayDeque<>();
    private CompletableFuture<ClassicLink> connecting;
    private ClassicLink link;
    private final Game.Breaking breaking = new Game.Breaking();

    public void captureBreaking(Object renderer, Object hit) {
        if (ready && link != null) breaking.capture(renderer, hit, link::breakProgress);
    }
    public void renderBreaking(Object renderer, float delta) {
        if (ready) breaking.render(renderer, client, delta);
    }
    @Override public void breakProgress(DataInputStream input) throws IOException {
        breaking.receive(input);
    }
    private InfdevConnectScreen prompt;
    private C_64041439 local, online;
    private Path streamedWorldDirectory;
    private final InfdevContainerClient containers;
    private final Map<Integer, C_42232651> droppedItems = new HashMap<>();
    private final Map<Integer, PoseInterpolation> itemMotion = new HashMap<>();
    private final Map<Integer, AlphaMobMotion> alphaMobs = new HashMap<>();
    private int entityGeneration;
    private final Map<Integer, C_42232651> riderCarts = new HashMap<>();
    private final java.util.Set<C_42232651> minecarts = new java.util.HashSet<>();
    private C_42232651 localCart;
    private int localPlayerId = -1;
    private final Map<Long, Object> marchChunks = new java.util.HashMap<>();
    private C_57778754 localPlayer;
    private Object localController;
    private boolean streamControllerInstalled;
    private Pose spawn;
    private long deadline;
    private long clockReceived;
    private int serverTime;
    private boolean hasServerTime;
    private boolean ready, respawning;
    private long lastRespawnRequest;
    private byte[] lastInventory;
    private final java.util.Set<Integer> pickupItems = new java.util.HashSet<>();
    private int reportedHealth = 20;
    private C_34859172 remoteRenderer;

    public InfdevClient(Minecraft client) {
        this.client = client;
        containers = new InfdevContainerClient(client);
    }

    public static boolean openContainer(C_64041439 world, int x, int y, int z) {
        InfdevClient self = attached;
        if (!usesServerContainers() || self == null ||
                self.online != world || !self.ready || self.link == null) return false;
        if (!BuildProfile.CURRENT.infdevEntities() && world.m_33234383(x, y, z) == 58) return false;
        self.containers.open(self.link, x, y, z);
        return true;
    }

    public boolean clickContainer(Object screen, int x, int y, int button) {
        return link != null && containers.click(link, screen, x, y, button);
    }

    public void changingScreen(Object screen) {
        containers.closeIfLeaving(link, screen);
    }

    public boolean requestPersonalInventory(C_85740840 screen) {
        if (!usesServerContainers() || !BuildProfile.CURRENT.infdevEntities()
                || !ready || link == null || !(screen instanceof C_85589673)) return false;
        return containers.requestInventory(link, screen);
    }

    @Override public void container(java.io.DataInputStream data) throws IOException {
        if (usesServerContainers()) containers.receive(data);
    }

    private static boolean usesServerContainers() {
        return BuildProfile.CURRENT == BuildProfile.INFDEV_20100227 || BuildProfile.CURRENT.infdevUsesMarch20Generator() ||
            BuildProfile.CURRENT == BuildProfile.INFDEV_20100325_1640 || BuildProfile.CURRENT.infdevAlphaSave();
    }
    public boolean online() { return link != null && online != null; }

    public void connect(ClassicAddress address, InfdevConnectScreen prompt) {
        this.prompt = prompt;
        deadline = System.nanoTime() + 20_000_000_000L;
        if (client.f_69329575 == null) client.f_69329575 = new C_87604186("Player", "");
        String name = client.f_69329575.f_18340302;
        connecting = CompletableFuture.supplyAsync(() -> {
            try {
                return ClassicLink.connect(address, name);
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        });
    }

    public void tick() {
        try {
            if (connecting != null && connecting.isDone()) {
                link = connecting.join();
                connecting = null;
            }
            if (link != null) {
                ClassicLink current = link;
                current.poll(this);
                tickAlphaMobs();
                flushInitialBlockLight();
                flushChunkRebuilds();
                if (link == current && current.closed()) rejected("Connection closed");
            }
            if ((connecting != null || prompt != null) && System.nanoTime() > deadline) rejected("Connection timed out");
        } catch (IOException | RuntimeException failure) {
            Throwable detail = failure.getCause() == null ? failure : failure.getCause();
            if (!(failure instanceof CompletionException) && !(failure instanceof IOException)) {
                System.err.println(BuildProfile.CURRENT.multiplayerName() + " failed to apply a server update for " + BuildProfile.CURRENT.id);
                failure.printStackTrace(System.err);
            }
            rejected(detail.getMessage() == null ? "Connection failed" : detail.getMessage());
        }
    }

    @Override public void explosion(java.io.DataInputStream input) throws IOException {
        if (!BuildProfile.CURRENT.infdevEntities() || online == null) return;
        int count = input.readUnsignedShort();
        if (count > 256 || input.available() != count * 24) throw new IOException("Invalid explosion particles");
        for (int i = 0; i < count; i++) {
            double x = input.readFloat(), y = input.readFloat(), z = input.readFloat();
            double vx = input.readFloat(), vy = input.readFloat(), vz = input.readFloat();
            Game.call(online, "m_35448615", "explode", x, y, z, vx, vy, vz);
        }
    }

    @Override public void itemEntities(java.io.DataInputStream input) throws IOException {
        if (!BuildProfile.CURRENT.infdevEntities() || online == null) return;
        boolean preview = BuildProfile.REWRITE;
        if (preview && input.readInt() != entityGeneration) return;
        readEntityStates(input, !preview, true, !preview);
    }

    @Override public void entityRoster(DataInputStream input) throws IOException {
        if (!BuildProfile.REWRITE || online == null) return;
        entityGeneration = input.readInt();
        int removes = input.readUnsignedShort();
        if (removes > Wire.MAX_ENTITIES) throw new IOException("Too many entity removals");
        for (int i = 0; i < removes; i++) {
            int id = input.readInt();
            C_42232651 entity = droppedItems.remove(id);
            if (BuildProfile.REWRITE_FISHING && entity != null && client.f_28396371 != null
                    && Game.get(client.f_28396371, "f_99754174") == entity)
                Game.put(client.f_28396371, "f_99754174", null);
            alphaMobs.remove(id);
            itemMotion.remove(id);
            minecarts.remove(entity);
            if (entity != null) riderCarts.values().removeIf(cart -> cart == entity);
        }
        readEntityStates(input, true, false, false);
    }

    private void readEntityStates(DataInputStream input, boolean canSpawn, boolean completeCartStates,
                                  boolean completeEntityList) throws IOException {
        int count = input.readUnsignedShort();
        if (count > Wire.MAX_ENTITIES) throw new IOException("Too many Infdev drops");
        java.util.Set<Integer> seen = completeEntityList ? new java.util.HashSet<>() : null;
        long now = System.nanoTime();
        boolean alpha = BuildProfile.CURRENT.alpha();
        if (completeCartStates) {
            riderCarts.clear();
            minecarts.clear();
        }
        for (int i = 0; i < count; i++) {
            int id = input.readInt();
            int kind = input.readUnsignedByte();
            float x = input.readFloat(), y = input.readFloat(), z = input.readFloat();
            float yaw = input.readFloat(), pitch = input.readFloat();
            int age = input.readInt();
            float spin = kind == 0 ? input.readFloat() : 0;
            StackData stack = kind == 0 ? StackData.read(input) : null;
            if (kind == 0 && stack == null) continue;
            if (seen != null) seen.add(id);
            C_42232651 model = droppedItems.get(id);
            if (kind == EntityKind.PAINTING.ordinal()) {
                int tileX = input.readInt(), tileY = input.readInt(), tileZ = input.readInt();
                int direction = input.readUnsignedByte(), artwork = input.readUnsignedByte();
                if (model == null && canSpawn) droppedItems.put(id, newPainting(tileX, tileY, tileZ, direction, artwork));
                continue;
            }
            boolean mobKind = kind >= 1 && kind <= 6 || kind >= EntityKind.SLIME.ordinal()
                    && kind <= EntityKind.ZOMBIE_PIGMAN.ordinal();
            float body = mobKind ? input.readFloat() : 0;
            float stride = mobKind ? input.readFloat() : 0;
            float phase = mobKind ? input.readFloat() : 0;
            int hurt = mobKind ? input.readUnsignedByte() : 0;
            int death = mobKind ? input.readUnsignedByte() : 0;
            boolean first = model == null;
            if (first && !canSpawn) continue;
            if (first) {
                model = newEntity(kind, x, y, z, stack);
                Game.call(model, "m_70517412", (double)x, (double)y, (double)z);
                droppedItems.put(id, model);
            }
            boolean alphaMob = alpha && mobKind;
            if (!alphaMob) {
                model.f_09368719 = model.f_78826675;
                model.f_93723721 = model.f_31030949;
                model.f_84066837 = model.f_97691941;
                Game.call(model, "m_70517412", (double)x, (double)y, (double)z);
                model.f_74900774 = model.f_80130373;
                model.f_45219594 = model.f_03549461;
                model.f_80130373 = yaw;
                model.f_03549461 = pitch;
                if (alpha && (kind == 0 || kind == EntityKind.MINECART.ordinal())) {
                    model.f_09368719 = model.f_78826675;
                    model.f_93723721 = model.f_31030949;
                    model.f_84066837 = model.f_97691941;
                    model.f_74900774 = yaw;
                    model.f_45219594 = pitch;
                }
            }
            if (kind == 0) {
                C_06774341 drop = (C_06774341) model;
                if (!alpha || BuildProfile.REWRITE) {
                    itemMotion.computeIfAbsent(id, ignored -> BuildProfile.REWRITE
                            ? new PoseInterpolation(Wire.TICK_NANOS, new int[0])
                            : new PoseInterpolation(new int[0])).update(new float[] {x, y, z, age}, now);
                }
                drop.f_48081161 = age;
                drop.f_66400805 = spin;
                if (drop.f_15367317 == null || !stack.matches(drop.f_15367317.f_59294634,
                        drop.f_15367317.f_60602012, drop.f_15367317.f_28304574)) {
                    drop.f_15367317 = item(stack);
                }
            } else if (kind == 9) {
                Game.put(model, "f_66242390", age);
            } else if (mobKind) {
                C_74425583 mob = (C_74425583) model;
                if (alphaMob) {
                    AlphaMobMotion motion = alphaMobs.computeIfAbsent(id, ignored -> new AlphaMobMotion());
                    motion.receive(x, y, z, yaw, pitch, body);
                    if (first) applyAlphaMobPose(mob, motion);
                } else {
                    mob.f_14416847 = mob.f_21972499;
                    mob.f_21972499 = body;
                    mob.f_47083104 = mob.f_18020014;
                    mob.f_18020014 = stride;
                    mob.f_00715684 = phase;
                }
                mob.f_51635995 = hurt;
                mob.f_74213954 = death;
                mob.f_41909716 = age & Wire.ENTITY_AGE_MASK;
                Game.put(mob, "f_56993461", (age & Wire.ENTITY_BURNING) != 0 ? 1 : 0);
                if (kind == EntityKind.SHEEP.ordinal()) {
                    Game.put(mob, "f_10651710", (age & Wire.ENTITY_SHEARED) != 0);
                }
                if (kind == EntityKind.GHAST.ordinal() && BuildProfile.REWRITE_BOATS) {
                    int charge = (age & Wire.ENTITY_GHAST_CHARGE_MASK) >>> Wire.ENTITY_GHAST_CHARGE_SHIFT;
                    mob.f_41909716 &= ~Wire.ENTITY_GHAST_CHARGE_MASK;
                    Game.put(mob, "f_60724476", Game.integer(mob, "f_18127644"));
                    Game.put(mob, "f_18127644", charge);
                    Game.put(mob, "f_23055058", charge > 10 ? "/mob/ghast_fire.png" : "/mob/ghast.png");
                }
                if (kind == EntityKind.SLIME.ordinal()) {
                    int size = age >>> Wire.ENTITY_SLIME_SIZE_SHIFT;
                    if (size > 0 && Game.integer(mob, "f_13014900") != size)
                        Game.call(mob, "m_52675384", size);
                }
            } else if (kind == 8) {
                int previous = Game.integer(model, "f_25392235");
                Game.put(model, "f_25392235", age);
                if (age < previous) Game.call(online, "m_35448615", "smoke",
                        (double)x, y + 0.5, (double)z, 0.0, 0.0, 0.0);
            } else if (kind == EntityKind.FISHING_BOBBER.ordinal()) {
                int ownerId = age - 1;
                InfdevRemotePlayer avatar = avatars.get(ownerId);
                Object owner = ownerId < 0 ? null : ownerId == localPlayerId ? client.f_28396371
                        : avatar == null ? null : avatar.model;
                Game.put(model, "f_79785162", owner);
                if (owner != null && ownerId == localPlayerId) Game.put(owner, "f_99754174", model);
            } else if (EntityKind.isRideable(kind)) {
                minecarts.add(model);
                if (kind == EntityKind.MINECART.ordinal() && BuildProfile.REWRITE_CART_VARIANTS)
                    Game.put(model, "f_71042462", age >>> Wire.ENTITY_CART_VARIANT_SHIFT);
                int rider = age & Wire.ENTITY_CART_RIDER_MASK;
                if (BuildProfile.CURRENT.infdevMinecartRiding() && rider > 0) riderCarts.put(rider - 1, model);
            }
        }
        if (seen != null) {
            alphaMobs.keySet().retainAll(seen);
            droppedItems.keySet().retainAll(seen);
            itemMotion.keySet().retainAll(seen);
        }
        C_42232651 seat = riderCarts.get(localPlayerId);
        if (BuildProfile.CURRENT.infdevMinecartRiding() && client.f_28396371 != null && (seat != null || localCart != null)) {
            Game.put(client.f_28396371, "f_03824457", seat);
            localCart = seat;
            followMinecart();
        }
    }

    @Override public void localPlayerId(int id) { localPlayerId = id; }

    public boolean interactMinecart() {
        C_57778754 player = client.f_28396371;
        if (localPlayerId < 0 || !ready || link == null || player == null || player.f_05442563 <= 0) return false;
        C_42232651 target = localCart == null ? lookedAtMinecart(player) : localCart;
        if (target == null) return false;
        sendPosition(true);
        if (localCart == null && BuildProfile.REWRITE_CART_VARIANTS
                && target.getClass().getName().equals("net.minecraft.unmapped.C_21479319")
                && Game.integer(target, "f_71042462") != 0) {
            containers.open(link, player.f_29439708.f_13682807, Wire.CART_MENU_Y, 0);
        } else link.interactMinecart();
        return true;
    }

    private C_42232651 lookedAtMinecart(C_57778754 player) {
        double yaw = Math.toRadians(player.f_80130373), pitch = Math.toRadians(player.f_03549461);
        double dx = -Math.sin(yaw) * Math.cos(pitch), dy = -Math.sin(pitch);
        double dz = Math.cos(yaw) * Math.cos(pitch);
        C_42232651 target = null;
        double nearest = 4.125;
        for (C_42232651 cart : minecarts) {
            C_82690114 box = cart.f_00583773;
            for (double step = 0; step <= 4 && step < nearest; step += .125) {
                double x = player.f_78826675 + step * dx;
                double y = player.f_31030949 + step * dy;
                double z = player.f_97691941 + step * dz;
                if (x >= box.f_87518512 && x <= box.f_89130367 && y >= box.f_80314167
                        && y <= box.f_98553650 && z >= box.f_85940458 && z <= box.f_24562106) {
                    target = cart;
                    nearest = step;
                    break;
                }
            }
        }
        return target;
    }

    private double seatOffset(C_42232651 cart) {
        return BuildProfile.CURRENT.id.compareTo("inf-20100629") < 0 ? 1.62f + (Double)Game.get(cart, "f_80031494")
                : 1.62f + (Double) Game.call(cart, "m_67892865");
    }

    private void followMinecart() {
        C_57778754 player = client.f_28396371;
        if (localCart == null || player == null || player.f_05442563 <= 0) return;
        double offset = seatOffset(localCart);
        Game.call(player, "m_70517412", localCart.f_78826675, localCart.f_31030949 + offset, localCart.f_97691941);
        player.f_09368719 = localCart.f_09368719;
        player.f_93723721 = localCart.f_93723721 + offset;
        player.f_84066837 = localCart.f_84066837;
        player.f_24826402 = player.f_35148123 = player.f_21201587 = 0;
    }

    private C_57523413 newPainting(int x, int y, int z, int direction, int artwork) throws IOException {
        C_96621941[] motives = C_96621941.values();
        if (direction > 3 || artwork >= motives.length) throw new IOException("Invalid Infdev painting");
        try {
            java.lang.reflect.Constructor<C_57523413> constructor = C_57523413.class.getDeclaredConstructor(C_64041439.class);
            constructor.setAccessible(true);
            C_57523413 painting = constructor.newInstance(online);
            Game.put(painting, "f_76572796", x);
            Game.put(painting, "f_51848703", y);
            Game.put(painting, "f_77778606", z);
            Game.put(painting, "f_70943761", motives[artwork]);
            Game.call(painting, "m_05167670", direction);
            painting.f_09368719 = painting.f_78826675;
            painting.f_93723721 = painting.f_31030949;
            painting.f_84066837 = painting.f_97691941;
            return painting;
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot render original Infdev painting", failure);
        }
    }

    private C_42232651 newEntity(int kind, float x, float y, float z, StackData stack) throws IOException {
        if (kind == 0) return new C_06774341(online, x, y, z, item(stack));
        try {
            if (kind == 8) {
                return (C_42232651) Game.type(client, "C_09140510").getConstructor(C_64041439.class,
                        float.class, float.class, float.class).newInstance(online, x, y, z);
            }
            if (kind == 9) {
                return (C_42232651) Game.type(client, "C_29057998").getConstructor(C_64041439.class,
                        C_74425583.class).newInstance(online, client.f_28396371);
            }
            if (kind == EntityKind.MINECART.ordinal()) {
                return (C_42232651) Game.type(client, "C_21479319").getConstructor(C_64041439.class,
                        double.class, double.class, double.class).newInstance(online, (double)x, (double)y, (double)z);
            }
            if (kind == EntityKind.BOAT.ordinal()) {
                return (C_42232651) Game.type(client, "C_13860305").getConstructor(C_64041439.class,
                        double.class, double.class, double.class).newInstance(online, (double)x, (double)y, (double)z);
            }
            if (kind == EntityKind.FISHING_BOBBER.ordinal()) {
                return (C_42232651) Game.type(client, "C_71021207").getConstructor(C_64041439.class).newInstance(online);
            }
            if (kind == EntityKind.FIREBALL.ordinal()) {
                return (C_42232651) Game.type(client, "C_34253829").getConstructor(C_64041439.class).newInstance(online);
            }
            if (kind >= EntityKind.SLIME.ordinal() && kind <= EntityKind.ZOMBIE_PIGMAN.ordinal()) {
                String[] alphaMobs = {"C_22077616", "C_88238998", "C_58653554", "C_62568306"};
                return (C_42232651) Game.type(client, alphaMobs[kind - EntityKind.SLIME.ordinal()])
                        .getConstructor(C_64041439.class).newInstance(online);
            }
            String[] mobs = {"C_87105418", "C_99730074", "C_95265987", "C_04428890", "C_83194342", "C_43112843"};
            if (kind < 1 || kind > mobs.length) throw new IOException("Unexpected Infdev entity type " + kind);
            return (C_42232651) Game.type(client, mobs[kind - 1]).getConstructor(C_64041439.class).newInstance(online);
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot render server Infdev entity " + kind, failure);
        }
    }

    @Override public void sound(String name, float x, float y, float z, float volume, float pitch) {
        if (BuildProfile.CURRENT.infdevEntities() && ready)
            client.f_52467463.m_03593803(name, x, y, z, volume, pitch);
    }

    public static boolean useServerItem(C_64041439 world) {
        if (attached == null || attached.online != world) return false;
        InfdevClient self = attached;
        C_57778754 player = self.client.f_28396371;
        if (self.ready && player != null && player.f_05442563 > 0 && self.link != null) {
            self.sendPosition(true);
            if (self.link != null) self.link.useHeld(player.f_29439708.f_13682807);
        }
        return true;
    }

    public static boolean useServerBoat(C_64041439 world) {
        return BuildProfile.REWRITE_BOATS && hidesLocalDrops(world) && useServerItem(world);
    }

    public static boolean useServerFishingRod(C_64041439 world) {
        return BuildProfile.REWRITE_FISHING && useServerItem(world);
    }

    private long nextToolUse;

    public static boolean alphaCircuitItem(int id) { return InfdevItems.alphaCircuitItem(id); }

    public static boolean usesServerCircuit(C_64041439 world, int id) {
        return hidesLocalDrops(world) && InfdevItems.alphaCircuitBlock(id);
    }

    public static boolean activateServerCircuit(C_64041439 world, int x, int y, int z) {
        if (!hidesLocalDrops(world)) return false;
        InfdevClient self = attached;
        if (self.ready && self.link != null && !awaitingChunk(world, x, z))
            self.link.useOnBlock(x, y, z, 0, 255);
        return true;
    }

    public static Boolean useServerTool(C_64041439 world, C_88708284 item, int x, int y, int z, int face) {
        if (!hidesLocalDrops(world)) return null;
        InfdevClient self = attached;
        C_57778754 player = self.client.f_28396371;
        if (!self.ready || self.spawn != null || self.respawning || player == null
                || player.f_05442563 <= 0 || self.link == null || awaitingChunk(world, x, z)) return false;
        int id = item.f_59294634;
        if (id >= 290 && id <= 294) {
            int block = world.m_33234383(x, y, z);
            if (block != 2 && block != 3) return false;
        }
        long now = System.nanoTime();
        if (now < self.nextToolUse) return false;
        self.nextToolUse = now + Wire.TICK_NANOS;
        self.link.useOnBlock(x, y, z, face, player.f_29439708.f_13682807);
        return true;
    }

    @Override public void pickup(int collector, boolean arrow, int entity, float x, float y, float z,
                                 StackData stack) throws IOException {
        if (!BuildProfile.CURRENT.infdevEntities() || !ready || online == null) return;
        java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        float pitch = ((random.nextFloat() - random.nextFloat()) * .7f + 1f) * 2f;
        client.f_52467463.m_03593803("random.pop", x, y, z, .2f, pitch);
        C_42232651 model = droppedItems.remove(entity);
        alphaMobs.remove(entity);
        PoseInterpolation motion = itemMotion.remove(entity);
        if (model == null) {
            model = newEntity(arrow ? 9 : 0, x, y, z, stack);
            Game.call(model, "m_70517412", (double) x, (double) y, (double) z);
        } else if (motion != null) {
            float amount = motion.progress(System.nanoTime());
            double renderX = motion.value(0, amount), renderY = motion.value(1, amount), renderZ = motion.value(2, amount);
            Game.call(model, "m_70517412", renderX, renderY, renderZ);
            model.f_09368719 = renderX;
            model.f_93723721 = renderY;
            model.f_84066837 = renderZ;
        }
        if (collector == 0 && client.f_28396371 != null) {
            pickupItems.add(stack.id);
            if (BuildProfile.CURRENT.alphaCountedPickup())
                Game.call(client.f_28396371, "m_44124769", model, stack.count);
            else Game.call(client.f_28396371, "m_44124769", model);
        } else {
            InfdevRemotePlayer remote = avatars.get(collector);
            if (remote != null) {
                try {
                    if (remotePickupEffect == null) {
                        Class<?> effectType = Game.type(client, "C_82879708");
                        try {
                            remotePickupEffect = effectType.getConstructor(C_64041439.class, C_42232651.class,
                                    C_42232651.class, float.class);
                        } catch (NoSuchMethodException earlierBuild) {
                            remotePickupEffect = effectType.getConstructor(C_64041439.class, C_42232651.class,
                                    C_74425583.class, float.class);
                        }
                    }
                    Object effect = remotePickupEffect.newInstance(online, model, remote.model, -.5f);
                    Game.call(Game.get(client, "f_49464910"), "m_20116138", effect);
                } catch (ReflectiveOperationException failure) {
                    throw new IOException("Cannot create native Infdev pickup animation", failure);
                }
            }
        }
    }

    public boolean dropSelected() {
        if (!BuildProfile.CURRENT.infdevEntities() || !ready || spawn != null ||
                client.f_28396371 == null) return false;
        C_57778754 player = client.f_28396371;
        publishInventory(player);
        if (link != null) link.drop(player.f_29439708.f_13682807);
        return true;
    }

    public void tickNativeEntities(C_64041439 level) {
        if (canTickPlayer(level)) Game.call(level, "m_57128635");
    }

    private boolean tickingNativeWorld;

    public void tickNativeWorld(C_64041439 level) {
        if (!canTickPlayer(level)) return;
        tickingNativeWorld = serverTicksFarms(level);
        try {
            level.m_77531466();
        } finally {
            tickingNativeWorld = false;
        }
    }

    public static boolean hidesLocalDrops(C_64041439 level) {
        return BuildProfile.CURRENT.infdevEntities() && attached != null && attached.online == level;
    }

    public static boolean serverTicksFarms(C_64041439 level) {
        return BuildProfile.CURRENT.infdevAlphaSave() && hidesLocalDrops(level);
    }

    public static boolean skipStreamedSave(C_64041439 level) {
        return BuildProfile.CURRENT.infdevAlphaSave() && attached != null
                && (attached.online == level || attached.retiringWorld == level);
    }

    public static boolean serverTicksEarlyFootsteps(C_64041439 level) {
        return attached != null && attached.online == level;
    }

    @Override public void worldTime(int time) throws IOException {
        int dayLength = BuildProfile.CURRENT.infdevDayLength();
        if (dayLength == 0) return;
        if (time >= dayLength) throw new IOException("Invalid Infdev world clock");
        serverTime = time;
        clockReceived = System.nanoTime();
        hasServerTime = true;
        syncWorldClock();
    }

    public void syncWorldClock() {
        if (online == null || !hasServerTime) return;
        int dayLength = BuildProfile.CURRENT.infdevDayLength();
        long elapsed = Math.min(5L, (System.nanoTime() - clockReceived) / Wire.TICK_NANOS);
        if (MarchProvider.setTime(online, marchChunks, (int) ((serverTime + elapsed) % dayLength)) &&
                BuildProfile.CURRENT.infdevEntities() && !received.isEmpty()) {
            occupiedSections.forEach((column, sections) -> {
                if (sections != 0) pendingChunkRebuilds.merge(column, sections, (a, b) -> a | b);
            });
        }
    }

    public void sendPosition() {
        sendPosition(false);
    }

    private void sendPosition(boolean ordered) {
        if (!ready || respawning || spawn != null || client.f_28396371 == null) return;
        followMinecart();
        C_57778754 p = client.f_28396371;
        int health = Math.max(0, p.f_05442563);
        if (lastInventory != null && health < reportedHealth) {
            link.reportDamage(health);
            reportedHealth = health;
        }
        if (health == 0) return;
        if (lastInventory != null) publishInventory(p);
        C_82690114 box = p.f_00583773;
        float vx = (float) p.f_24826402, vz = (float) p.f_21201587;
        if (BuildProfile.REWRITE_BOATS && localCart != null
                && localCart.getClass().getName().equals("net.minecraft.unmapped.C_13860305")) {
            Object input = Game.get(p, "f_92990329");
            float strafe = client.f_70816363 == null ? (Float) Game.get(input, "f_54482307") : 0;
            float forward = client.f_70816363 == null ? (Float) Game.get(input, "f_81168741") : 0;
            double yaw = Math.toRadians(p.f_80130373);
            double speed = .1 / Math.max(1, Math.hypot(strafe, forward));
            vx = (float) ((strafe * Math.cos(yaw) - forward * Math.sin(yaw)) * speed);
            vz = (float) ((forward * Math.cos(yaw) + strafe * Math.sin(yaw)) * speed);
        }
        link.position(new Pose((float)p.f_78826675,(float)p.f_31030949,(float)p.f_97691941,p.f_80130373,p.f_03549461,
                p.f_18020014,p.f_00715684,p.f_21972499),
            (float)box.f_87518512,(float)box.f_80314167,(float)box.f_85940458,
            (float)box.f_89130367,(float)box.f_98553650,(float)box.f_24562106,
            vx,(float)p.f_35148123,vz, ordered, p.f_29439708.f_13682807);
    }

    private byte[] inventoryFrame(C_57778754 player) throws IOException {
        StackData[] slots = new StackData[InfdevItems.SLOTS];
        for (int i = 0; i < slots.length; i++) {
            C_88708284 item = i < StackData.SLOTS ? player.f_29439708.f_35249023[i]
                : player.f_29439708.f_52412003[i - StackData.SLOTS];
            if (item != null && item.f_60602012 > 0) {
                slots[i] = new StackData(item.f_59294634, item.f_60602012, item.f_28304574);
            }
        }
        return Wire.frame(Wire.CHUNK_INVENTORY,out -> InfdevItems.write(out, slots));
    }

    private void publishInventory(C_57778754 player) {
        try {
            byte[] packet = inventoryFrame(player);
            if (!java.util.Arrays.equals(lastInventory, packet)) {
                lastInventory = packet;
                link.inventory(packet);
            }
        } catch (IOException failure) {
            rejected("Could not sync inventory");
        }
    }

    @Override public void chunkInventory(java.io.DataInputStream input) throws IOException {
        StackData[] slots = InfdevItems.read(input);
        if (input.available() != 0) throw new IOException("Invalid server inventory");
        C_57778754 player = client.f_28396371;
        C_88708284[] inventory = player.f_29439708.f_35249023;
        for (int slot = 0; slot < StackData.SLOTS; slot++) {
            C_88708284 previous = inventory[slot];
            C_88708284 replacement = item(slots[slot]);
            if (replacement != null && pickupItems.contains(replacement.f_59294634)
                    && (previous == null || previous.f_59294634 != replacement.f_59294634
                        || previous.f_60602012 < replacement.f_60602012)) {
                replacement.f_40714509 = 5;
            } else if (replacement != null && previous != null && previous.f_59294634 == replacement.f_59294634) {
                replacement.f_40714509 = previous.f_40714509;
            }
            inventory[slot] = replacement;
        }
        pickupItems.clear();
        for (int slot = 0; slot < InfdevItems.ARMOR; slot++) player.f_29439708.f_52412003[slot] = item(slots[slot + StackData.SLOTS]);
        lastInventory = inventoryFrame(player);
    }

    static C_88708284 item(StackData stack) {
        if (stack == null) return null;
        C_88708284 item = new C_88708284(stack.id, stack.count);
        item.f_28304574 = stack.metadata;
        return item;
    }

    public void attack() {
        C_57778754 local = client.f_28396371;
        if (!ready || spawn != null || respawning || local == null || local.f_05442563 <= 0) return;
        sendPosition(true);
        if (link != null) link.attack(local.f_29439708.f_13682807);
    }

    @Override public void health(int health) {
        int previous = reportedHealth;
        reportedHealth = health;
        C_57778754 local = client.f_28396371;
        if (local != null && ready && !respawning && health > previous && local.f_05442563 > 0) {
            local.m_36201314(health - local.f_05442563);
        } else if (local != null && (health < local.f_05442563 || respawning || !ready)) {
            local.f_08026980 = local.f_05442563;
            local.f_05442563 = health;
        }
    }

    @Override public void hurt(int id, int ticks, float direction, float x, float y, float z) {
        if (id == 0 && client.f_28396371 != null) {
            C_57778754 local = client.f_28396371;
            local.f_51635995 = local.f_08273840 = ticks;
            local.f_13392142 = direction;
            local.f_24826402 = x;
            local.f_35148123 = y;
            local.f_21201587 = z;
            if (BuildProfile.CURRENT == BuildProfile.INFDEV_20100627 || BuildProfile.CURRENT == BuildProfile.INFDEV_20100629) {
                client.f_52467463.m_03593803("random.hurt", (float) client.f_28396371.f_78826675,
                    (float) client.f_28396371.f_31030949, (float) client.f_28396371.f_97691941, 1f, 1f);
            } else Game.call(client.f_52467463, "m_61706856", "random.hurt", 1f, 1f);
        } else {
            hurtUntil.put(id, System.nanoTime() + ticks * Wire.TICK_NANOS);
            InfdevRemotePlayer remote = avatars.get(id);
            if (remote != null) {
                Pose pose = remote.renderPose(System.nanoTime());
                client.f_52467463.m_03593803("random.hurt", pose.x, pose.y, pose.z, 1f, 1f);
            }
        }
    }

    @Override public void death(int id, boolean dead) {
        if (dead) deadSince.put(id, System.nanoTime());
        else deadSince.remove(id);
    }

    @Override public void armor(int id, StackData[] items) {
        if (id != 0) equipment.put(id, items);
    }

    public void sendChat(String message) { if (ready) link.chat(message); }
    public void openChat() { if (ready) client.m_52715402(new InfdevChatScreen()); }
    public boolean canChat() { return ready; }

    public void respawn() {
        long now = System.nanoTime();
        if (!ready || link == null || respawning && now - lastRespawnRequest < 1_000_000_000L) return;
        if (!respawning) sendPosition();
        respawning = true;
        lastRespawnRequest = now;
        link.respawn();
    }

    public void disconnect() {
        if (connecting != null) connecting.thenAccept(ClassicLink::close);
        connecting = null;
        breaking.clear();
        if (link != null) link.close();
        link = null;
        containers.closeIfLeaving(null, null);
        if (online != null || retiringWorld != null) {
            C_64041439 old = local;
            if (online != null) retiringWorld = online;
            online = local = null;
            if (streamControllerInstalled) Game.put(client, "f_17639899", localController);
            installWorld(old);
            if (localPlayer != null && old != null) {
                client.f_28396371 = localPlayer;
                if (!BuildProfile.CURRENT.alphaUsesPlayerList()) Game.put(old, "f_09723424", localPlayer);
            }
        }
        retiringWorld = null;
        cleanStreamedWorld();
        localPlayer = null;
        localController = null;
        streamControllerInstalled = false;
        changingDimension = false;
        resetStreamedWorld();
        messages.clear();
        prompt = null;
    }

    private void resetStreamedWorld() {
        ready = false;
        respawning = false;
        spawn = null;
        names.clear();
        hurtUntil.clear();
        deadSince.clear();
        equipment.clear();
        lastInventory = null;
        pickupItems.clear();
        reportedHealth = 20;
        hasServerTime = false;
        for (InfdevRemotePlayer avatar : avatars.values()) avatar.release();
        avatars.clear();
        received.clear();
        occupiedSections.clear();
        emittingSections.clear();
        pendingBlockLight.clear();
        nether = false;
        pendingChunkRebuilds.clear();
        lightPassDepth = 0;
        lastNetherLighting = 0;
        marchChunks.clear();
        droppedItems.clear();
        itemMotion.clear();
        alphaMobs.clear();
        entityGeneration = 0;
        riderCarts.clear();
        minecarts.clear();
        localCart = null;
        localPlayerId = -1;
    }

    @Override public void rejected(String reason) {
        InfdevConnectScreen screen = prompt;
        disconnect();
        if (screen == null) screen = new InfdevConnectScreen(null);
        screen.failed(reason);
        if (client.f_70816363 != screen) client.m_52715402(screen);
    }

    @Override public void chunkDimension(long seed, int height, int dimension) throws IOException {
        if (height != 128 || online != null) throw new IOException("Invalid Infdev world");
        if (dimension != 0 && (dimension != -1 || !BuildProfile.CURRENT.alphaNether()))
            throw new IOException("Unsupported Infdev dimension");
        if (!changingDimension) {
            local = client.f_26407825;
            localPlayer = client.f_28396371;
        }
        changingDimension = false;
        nether = dimension == -1;
        try {
            if (BuildProfile.CURRENT.infdevAlphaSave()) {
                streamedWorldDirectory = Files.createTempDirectory("infdevmp-client-");
                if (dimension == -1) {
                    Class<?> provider = Game.type(client, "C_90532916");
                    Object hell = provider.getMethod("m_09825512", int.class).invoke(null, -1);
                    online = C_64041439.class.getConstructor(java.io.File.class, String.class, long.class, provider)
                            .newInstance(streamedWorldDirectory.toFile(), "stream", seed, hell);
                } else {
                    online = C_64041439.class.getConstructor(java.io.File.class, String.class)
                            .newInstance(streamedWorldDirectory.toFile(), "stream");
                }
            } else {
                online = C_64041439.class.getConstructor().newInstance();
            }
        } catch (ReflectiveOperationException failure) {
            cleanStreamedWorld();
            throw new IOException("Cannot construct streamed Infdev world", failure);
        }
        if (BuildProfile.CURRENT.infdevDayLength() > 0) {
            try {
                MarchProvider.install(online, marchChunks);
            } catch (ReflectiveOperationException failure) {
                throw new IOException("Cannot install March Infdev chunk provider", failure);
            }
        }
        if (BuildProfile.CURRENT.alpha()) ensureStreamController();
        installWorld(online);
        retiringWorld = null;
    }

    private void ensureStreamController() throws IOException {
        if (streamControllerInstalled) return;
        try {
            Object controller = Game.type(client, "C_54765678").getConstructor(Minecraft.class).newInstance(client);
            localController = Game.get(client, "f_17639899");
            Game.put(client, "f_17639899", controller);
            streamControllerInstalled = true;
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot initialize the AlphaMP player controller", failure);
        }
    }

    private void installWorld(C_64041439 level) {
        if (BuildProfile.CURRENT.infdevApril() || BuildProfile.CURRENT.infdevEarlyJune()) Game.call(client, "m_49232044", level, "");
        else Game.call(client, BuildProfile.CURRENT.infdevUsesNewWorldSetter() ? "m_49232044" : "m_75727284", level);
    }

    private void cleanStreamedWorld() {
        if (streamedWorldDirectory == null) return;
        try (java.util.stream.Stream<Path> files = Files.walk(streamedWorldDirectory)) {
            for (Path file : (Iterable<Path>) files.sorted(java.util.Comparator.reverseOrder())::iterator) {
                Files.deleteIfExists(file);
            }
        } catch (IOException failure) {
            System.err.println("Could not clean " + BuildProfile.CURRENT.multiplayerName()
                    + " temporary world " + streamedWorldDirectory + ": " + failure);
        }
        streamedWorldDirectory = null;
    }

    @Override public void pcmpRestorePosition(Pose pose) {
        spawn = pose;
        finishSpawn();
    }
    @Override public void joinComplete() {
        ready = true;
        finishSpawn();
    }
    @Override public void snapshot(int w, int h, int d, byte[] blocks) {}
    @Override public void patch(int index, int block) {}
    private boolean changingDimension;
    private C_64041439 retiringWorld;
    @Override public void switchWorld() {
        if (online == null) return;
        containers.closeIfLeaving(null, null);
        breaking.clear();
        retiringWorld = online;
        online = null;
        cleanStreamedWorld();
        boolean waitingForRespawn = respawning;
        resetStreamedWorld();
        respawning = waitingForRespawn;
        changingDimension = true;
    }

    @Override public void chunk(int x, int z, byte[] blocks) throws IOException {
        byte[] metadata = null;
        if (blocks.length == 49152 && BuildProfile.CURRENT.infdevAlphaSave()) {
            metadata = java.util.Arrays.copyOfRange(blocks, 32768, blocks.length);
            blocks = java.util.Arrays.copyOf(blocks, 32768);
        }
        if (online == null || blocks.length != 32768) throw new IOException("Invalid Infdev chunk");
        try {
            final Map<?, ?> terrain;
            if (BuildProfile.CURRENT.infdevDayLength() > 0) {
                installingChunk = true;
                try {
                    MarchProvider.put(online, marchChunks, x, z, blocks, metadata);
                } finally {
                    installingChunk = false;
                }
                terrain = marchChunks;
                received.put(key(x,z), MarchProvider.key(x, z));
            } else {
                Object provider = Provider.PROVIDER.get(online);
                // The archived provider indexes block coordinates with an unsigned shift.
                Object nativeKey = Provider.KEY.newInstance(provider, x & 0x0fffffff, z & 0x0fffffff);
                @SuppressWarnings("unchecked") Map<Object, Object> nativeTerrain =
                        (Map<Object, Object>) Provider.CHUNKS.get(provider);
                nativeTerrain.put(nativeKey, Provider.CHUNK.newInstance(provider, blocks));
                terrain = nativeTerrain;
                received.put(key(x,z), nativeKey);
            }
            queueChunkRebuilds(x, z, blocks);
            if (nether) queueInitialBlockLight(x, z, blocks);
            finishSpawn();
            if ((!ready || client.f_28396371 == null) && spawn == null) return;
            C_57778754 player = client.f_28396371;
            int centerX = spawn == null ? ((int)Math.floor(player.f_78826675) >> 4) : ((int)Math.floor(spawn.x) >> 4);
            int centerZ = spawn == null ? ((int)Math.floor(player.f_97691941) >> 4) : ((int)Math.floor(spawn.z) >> 4);
            received.entrySet().removeIf(entry -> {
                long packed = entry.getKey();
                if (Math.abs((int)(packed >> 32) - centerX) <= 10 && Math.abs((int)packed - centerZ) <= 10) return false;
                terrain.remove(entry.getValue());
                occupiedSections.remove(packed);
                emittingSections.remove(packed);
                pendingBlockLight.remove(packed);
                pendingChunkRebuilds.remove(packed);
                return true;
            });
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Cannot install native Infdev chunk", failure);
        }
    }

    private void queueInitialBlockLight(int x, int z, byte[] blocks) {
        int emitters = 0;
        for (int index = 0; index < blocks.length && emitters != 255; index++) {
            if (MarchProvider.BlockLighting.emits(blocks[index] & 255)) emitters |= 1 << ((index & 127) >> 4);
        }
        emittingSections.put(key(x, z), emitters);
        // Newly arrived columns can receive light from sources in already streamed neighbors.
        for (int cx = x - 1; cx <= x + 1; cx++) {
            for (int cz = z - 1; cz <= z + 1; cz++) {
                long column = key(cx, cz);
                if (!received.containsKey(column)) continue;
                int sources = 0;
                for (int sx = cx - 1; sx <= cx + 1; sx++) {
                    for (int sz = cz - 1; sz <= cz + 1; sz++) {
                        sources |= emittingSections.getOrDefault(key(sx, sz), 0);
                    }
                }
                if (sources != 0) pendingBlockLight.merge(column, (sources | sources << 1 | sources >>> 1) & 255,
                        (previous, next) -> previous | next);
            }
        }
    }

    private void flushInitialBlockLight() {
        java.util.Iterator<Map.Entry<Long, Integer>> pending = pendingBlockLight.entrySet().iterator();
        for (int sectionsLeft = 8; sectionsLeft > 0 && pending.hasNext();) {
            Map.Entry<Long, Integer> entry = pending.next();
            long column = entry.getKey();
            int sections = entry.getValue();
            while (sections != 0 && sectionsLeft > 0) {
                int section = Integer.numberOfTrailingZeros(sections);
                sections &= sections - 1;
                sectionsLeft--;
                MarchProvider.BlockLighting.queue(online, (int) (column >> 32), (int) column, section, section + 1);
            }
            if (sections == 0) pending.remove();
            else entry.setValue(sections);
        }
    }

    private void queueChunkRebuilds(int x, int z, byte[] blocks) {
        int occupied = 0;
        for (int index = 0; index < blocks.length && occupied != 255; index++) {
            if (blocks[index] != 0) occupied |= 1 << ((index & 127) >> 4);
        }
        long column = key(x, z);
        Integer previous = occupiedSections.put(column, occupied);
        int changed = occupied | (previous == null ? 0 : previous);
        if (changed == 0) return;
        pendingChunkRebuilds.merge(column, changed, (a, b) -> a | b);
        int boundary = changed | changed << 1 | changed >>> 1;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                long neighbor = key(x + dx, z + dz);
                int sections = boundary & occupiedSections.getOrDefault(neighbor, 0);
                if (sections != 0) pendingChunkRebuilds.merge(neighbor, sections, (a, b) -> a | b);
            }
        }
    }

    private void flushChunkRebuilds() {
        if (pendingChunkRebuilds.isEmpty()) return;
        RendererAccess renderer = (RendererAccess) (Object) client.f_48619021;
        java.util.Iterator<Map.Entry<Long, Integer>> pending = pendingChunkRebuilds.entrySet().iterator();
        int budget = nether ? 20 : Integer.MAX_VALUE;
        while (budget > 0 && pending.hasNext()) {
            Map.Entry<Long, Integer> entry = pending.next();
            long column = entry.getKey();
            int x = (int) (column >> 32) << 4, z = (int) column << 4;
            int sections = entry.getValue();
            while (sections != 0 && budget > 0) {
                int low = Integer.numberOfTrailingZeros(sections), high = low;
                do {
                    sections &= ~(1 << high++);
                    budget--;
                } while (budget > 0 && (sections & (1 << high)) != 0);
                renderer.infdevDirty(x, low << 4, z, x + 15, (high << 4) - 1, z + 15);
            }
            if (sections == 0) pending.remove();
            else entry.setValue(sections);
        }
    }

    public static boolean drainStreamedNetherLighting(C_64041439 level) {
        InfdevClient session = attached;
        if (session == null || session.online != level || !session.nether) return false;
        long start = System.nanoTime();
        if (start - session.lastNetherLighting < Wire.TICK_NANOS) return true;
        session.lastNetherLighting = start;
        List<?> jobs = (List<?>) Game.get(level, "f_27929344");
        session.lightPassDepth++;
        try {
            for (int i = 0; !jobs.isEmpty() && i < 24 && System.nanoTime() - start < 2_000_000L; i++) {
                Object job = jobs.remove(jobs.size() - 1);
                Game.call(job, "m_60654935", level);
            }
        } finally {
            session.lightPassDepth--;
        }
        return true;
    }

    public static void lightingPass(C_64041439 level, boolean start) {
        InfdevClient session = attached;
        if (session != null && session.online == level) {
            session.lightPassDepth += start ? 1 : -1;
        }
    }

    public boolean deferLightingRebuild(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (!installingChunk && lightPassDepth <= 0) return false;
        if (maxY < 0 || minY >= 128) return true;
        int first = Math.max(0, minY) >> 4, last = Math.min(127, maxY) >> 4;
        int mask = ((1 << (last - first + 1)) - 1) << first;
        for (int x = minX >> 4; x <= maxX >> 4; x++) {
            for (int z = minZ >> 4; z <= maxZ >> 4; z++) {
                long column = key(x, z);
                int sections = mask & occupiedSections.getOrDefault(column, 0);
                if (sections != 0) pendingChunkRebuilds.merge(column, sections, (a, b) -> a | b);
            }
        }
        return true;
    }

    private void finishSpawn() {
        if (!ready || spawn == null || online == null || client.f_28396371 == null
                || awaitingChunk(online, (int)Math.floor(spawn.x), (int)Math.floor(spawn.z))) return;
        C_57778754 player = client.f_28396371;
        if (respawning) {
            setPose(player, spawn);
            player.m_44455199();
            player.f_05442563 = reportedHealth;
            player.f_56993461 = 0;
            player.f_30890759 = 300;
            player.f_42219270 = false;
            player.f_51635995 = 0;
            player.f_74213954 = 0;
            if (BuildProfile.CURRENT.infdevAlphaSave()
                    && !((java.util.List<?>) Game.call(online, "m_78152051")).contains(player)) {
                Game.call(online, "m_09670988", player);
            }
        }
        setPose(player, spawn);
        player.f_24826402 = player.f_35148123 = player.f_21201587 = 0;
        spawn = null;
        respawning = false;
        prompt = null;
        client.m_52715402(null);
    }

    @Override public void chunkBlock(int x, int y, int z, int block) {
        chunkBlock(x, y, z, block, 0);
    }

    @Override public void chunkBlock(int x, int y, int z, int block, int metadata) {
        if (online == null || y < 0 || y >= 128 || !received.containsKey(key(x >> 4, z >> 4))) return;
        if (nether && MarchProvider.BlockLighting.emits(block))
            emittingSections.merge(key(x >> 4, z >> 4), 1 << (y >> 4), (a, b) -> a | b);
        if (block != 0) occupiedSections.merge(key(x >> 4, z >> 4), 1 << (y >> 4), (a, b) -> a | b);
        int previous = online.m_33234383(x, y, z);
        if (block == 0 && previous != 0 && previous != 51) Game.breakParticles(client, x, y, z);
        applying = true;
        try {
            online.m_41448427(x,y,z,block);
            if (BuildProfile.CURRENT.infdevAlphaSave()) {
                Object chunk = marchChunks.get(MarchProvider.key(x >> 4, z >> 4));
                byte[] data = MarchProvider.metadata(chunk);
                int index = ((x & 15) * 16 + (z & 15)) * 128 + y;
                int shift = (index & 1) * 4, packed = index >> 1;
                byte updated = (byte) ((data[packed] & ~(15 << shift)) | metadata << shift);
                if (updated != data[packed]) {
                    data[packed] = updated;
                    ((RendererAccess) (Object) client.f_48619021).infdevDirty(x, y, z, x, y, z);
                }
            }
        }
        finally { applying = false; }
    }

    private boolean applying;
    private static InfdevClient attached;
    public void attach() { attached = this; }

    public static boolean awaitingChunk(C_64041439 level, int x, int z) {
        InfdevClient self = attached;
        return self != null && self.online == level && !self.received.containsKey(key(x >> 4, z >> 4));
    }

    public boolean canTickPlayer(C_64041439 level) {
        if (online != level) return true;
        C_57778754 player = client.f_28396371;
        if (player == null || spawn != null) return false;
        // Let native physics resume once terrain around the collision box has arrived.
        C_82690114 box = player.f_00583773;
        int minX = (int)Math.floor(box.f_87518512 - 1), maxX = (int)Math.floor(box.f_89130367 + 1);
        int minZ = (int)Math.floor(box.f_85940458 - 1), maxZ = (int)Math.floor(box.f_24562106 + 1);
        return !awaitingChunk(level, minX, minZ) && !awaitingChunk(level, minX, maxZ)
            && !awaitingChunk(level, maxX, minZ) && !awaitingChunk(level, maxX, maxZ);
    }

    public static boolean allowEdit(C_64041439 level, int x, int y, int z, int block) {
        InfdevClient self = attached;
        if (self == null || self.online != level || self.applying) return true;
        if (!self.ready || self.link == null || self.spawn != null || !self.received.containsKey(key(x >> 4,z >> 4))) return false;
        int previous = level.m_33234383(x, y, z);
        if (self.tickingNativeWorld) {
            if (previous == 2 && block == 3 || previous == 3 && block == 2) return false;
            if (BuildProfile.CURRENT.id.compareTo("inf-20100618") >= 0
                    && (previous >= 8 && previous <= 11 || block >= 8 && block <= 11)) return false;
        }
        C_57778754 player = self.client.f_28396371;
        int slot = player.f_29439708.f_13682807;
        self.link.edit(x, y, z, previous, block, slot, -1);
        return true;
    }

    private static long key(int x, int z) { return (long)x << 32 | (z & 0xffffffffL); }

    private static void setPose(C_40996800 entity, Pose pose) {
        entity.m_12877971(pose.x, pose.y - entity.f_85480687, pose.z, pose.yaw, pose.pitch);
        entity.f_09368719 = entity.f_78826675;
        entity.f_93723721 = entity.f_31030949;
        entity.f_84066837 = entity.f_97691941;
        entity.f_74900774 = pose.yaw;
        entity.f_45219594 = pose.pitch;
    }

    @Override public void playerName(int id, String name) { names.put(id, name); }
    @Override public void playerLeft(int id) {
        names.remove(id);
        hurtUntil.remove(id);
        deadSince.remove(id);
        equipment.remove(id);
        InfdevRemotePlayer avatar = avatars.remove(id);
        if (avatar != null) avatar.release();
    }
    @Override public void playerPose(int id, Pose pose) {
        if (!names.containsKey(id) || online == null) return;
        long now = System.nanoTime();
        InfdevRemotePlayer remote = avatars.get(id);
        if (remote == null) {
            boolean singlePlayerField = !BuildProfile.CURRENT.alphaUsesPlayerList();
            Object player = singlePlayerField ? Game.get(online, "f_09723424") : null;
            C_40996800 avatar = new C_40996800(online);
            if (singlePlayerField) Game.put(online, "f_09723424", player);
            String name = names.get(id);
            EarlySkin skin = name.matches("[A-Za-z0-9_]{1,16}") ? new EarlySkin(client.f_45465196, name) : null;
            avatars.put(id, new InfdevRemotePlayer(avatar, skin, pose, now));
        } else remote.receive(pose, now);
    }

    public void renderMarchPlayers(float delta) {
        if (BuildProfile.CURRENT != BuildProfile.INFDEV_20100313 || !ready || online == null ||
                client.f_28396371 == null) return;
        // March returns before setting up the entity renderer. Initialize it for remote players only.
        C_57778754 player = client.f_28396371;
        Game.call(C_32232284.f_14776289, "m_62512441", online, client.f_45465196, player, delta);
        drawCameraRelative(delta, player);
    }

    private void drawCameraRelative(float delta, C_57778754 player) {
        // March draws its chunks relative to the camera, leaving the view matrix untranslated.
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(-lerp(player.f_09368719, player.f_78826675, delta),
                    -lerp(player.f_93723721, player.f_31030949, delta),
                    -lerp(player.f_84066837, player.f_97691941, delta));
            long now = System.nanoTime();
            drawPlayers(delta);
            for (Map.Entry<Integer, C_42232651> entry : droppedItems.entrySet()) {
                C_42232651 model = entry.getValue();
                PoseInterpolation motion = itemMotion.get(entry.getKey());
                float amount = motion == null ? delta : motion.progress(now);
                double x = motion == null ? lerp(model.f_09368719, model.f_78826675, delta) : motion.value(0, amount);
                double y = motion == null ? lerp(model.f_93723721, model.f_31030949, delta) : motion.value(1, amount);
                double z = motion == null ? lerp(model.f_84066837, model.f_97691941, delta) : motion.value(2, amount);
                if (BuildProfile.CURRENT.alpha() && model != localCart
                        && (model instanceof C_06774341 && motion == null || minecarts.contains(model))) {
                    x = AlphaMobMotion.wirePosition(x);
                    y = AlphaMobMotion.wirePosition(y);
                    z = AlphaMobMotion.wirePosition(z);
                }
                double dx = x - player.f_78826675, dy = y - player.f_31030949, dz = z - player.f_97691941;
                if (dx * dx + dy * dy + dz * dz >= 16384
                        || awaitingChunk(online, (int) Math.floor(x), (int) Math.floor(z))) continue;
                float shade = online.m_80119644((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
                GL11.glColor4f(shade, shade, shade, 1);
                if (motion == null) {
                    C_32232284.f_14776289.m_81887182(model, x, y, z, model.f_80130373, delta);
                } else {
                    C_06774341 drop = (C_06774341) model;
                    int serverAge = drop.f_48081161;
                    float age = motion.value(3, amount);
                    drop.f_48081161 = (int) age;
                    try {
                        C_32232284.f_14776289.m_81887182(drop, x, y, z, drop.f_80130373, age - drop.f_48081161);
                    } finally {
                        drop.f_48081161 = serverAge;
                    }
                }
            }
        } finally {
            GL11.glColor4f(1, 1, 1, 1);
            GL11.glPopMatrix();
        }
    }

    private void tickAlphaMobs() {
        for (Map.Entry<Integer, AlphaMobMotion> entry : alphaMobs.entrySet()) {
            C_74425583 mob = (C_74425583) droppedItems.get(entry.getKey());
            AlphaMobMotion motion = entry.getValue();
            motion.tick();
            mob.f_09368719 = mob.f_78826675;
            mob.f_93723721 = mob.f_31030949;
            mob.f_84066837 = mob.f_97691941;
            mob.f_74900774 = mob.f_80130373;
            mob.f_45219594 = mob.f_03549461;
            mob.f_14416847 = mob.f_21972499;
            mob.f_47083104 = mob.f_18020014;
            applyAlphaMobPose(mob, motion);
        }
    }

    private static void applyAlphaMobPose(C_74425583 mob, AlphaMobMotion motion) {
        Game.call(mob, "m_70517412", motion.x, motion.y, motion.z);
        mob.f_80130373 = motion.yaw;
        mob.f_03549461 = motion.pitch;
        mob.f_21972499 = motion.body;
        mob.f_18020014 = motion.stride;
        mob.f_00715684 = motion.phase;
    }

    public void renderPlayers(float delta) {
        if (BuildProfile.CURRENT == BuildProfile.INFDEV_20100313) return;
        if (BuildProfile.CURRENT.infdevEntities()) {
            if (ready && client.f_28396371 != null) drawCameraRelative(delta, client.f_28396371);
        } else drawPlayers(delta);
    }

    private void drawPlayers(float delta) {
        C_57778754 player = client.f_28396371;
        if (!ready || player == null) return;
        if (remoteRenderer == null) {
            remoteRenderer = new C_34859172();
            remoteRenderer.m_89209993(C_32232284.f_14776289);
        }
        float cameraYaw = (float) lerp(player.f_74900774, player.f_80130373, delta);
        float cameraPitch = (float) lerp(player.f_45219594, player.f_03549461, delta);
        long now = System.nanoTime();
        for (Map.Entry<Integer, InfdevRemotePlayer> entry : avatars.entrySet()) {
            InfdevRemotePlayer remote = entry.getValue();
            Pose pose = remote.renderPose(now);
            C_42232651 cart = riderCarts.get(entry.getKey());
            if (BuildProfile.CURRENT.infdevMinecartRiding()) Game.put(remote.model, "f_03824457", cart);
            if (cart != null) {
                double x = lerp(cart.f_09368719, cart.f_78826675, delta);
                double y = lerp(cart.f_93723721, cart.f_31030949, delta);
                double z = lerp(cart.f_84066837, cart.f_97691941, delta);
                if (BuildProfile.CURRENT.alpha()) {
                    x = AlphaMobMotion.wirePosition(x);
                    y = AlphaMobMotion.wirePosition(y);
                    z = AlphaMobMotion.wirePosition(z);
                }
                pose = new Pose((float)x, (float)(y + seatOffset(cart)), (float)z,
                        pose.yaw, pose.pitch, 0, 0, pose.bodyYaw);
            }
            double distance = pose.distanceSquared((float) player.f_78826675, (float) player.f_31030949,
                (float) player.f_97691941);
            if (distance >= 16384) continue;
            remote.apply(pose, delta);
            int id = entry.getKey();
            remote.model.f_51635995 = now < hurtUntil.getOrDefault(id, 0L) ? 1 : 0;
            long death = deadSince.getOrDefault(id, 0L);
            remote.model.f_74213954 = death == 0 ? 0 : Math.min(20, 1 + (int)((now - death) / Wire.TICK_NANOS));
            StackData[] worn = equipment.get(id);
            if (worn != null) {
                for (int i = 0; i < worn.length; i++) {
                    C_88708284 equipped = remote.model.f_29439708.f_52412003[i];
                    StackData required = worn[i];
                    if (required == null || equipped == null ||
                            !required.matches(equipped.f_59294634, equipped.f_60602012, equipped.f_28304574)) {
                        remote.model.f_29439708.f_52412003[i] = item(required);
                    }
                }
            }
            // The native dispatcher sets this before drawing an entity. This
            // separate renderer keeps remote limb transforms out of the local hand.
            float shade = remote.model.m_95186532(delta);
            GL11.glPushAttrib(GL11.GL_CURRENT_BIT);
            try {
                GL11.glColor4f(shade, shade, shade, 1);
                if (remote.skin != null) remote.skin.beginRender();
                remoteRenderer.m_58971924(remote.model, pose.x, pose.y, pose.z, pose.yaw, delta);
            } finally {
                EarlySkin.endRender();
                GL11.glPopAttrib();
            }
            String name = names.get(entry.getKey());
            if (name != null) renderName(name, pose.x, pose.y + .62, pose.z, cameraYaw, cameraPitch, distance);
        }
    }

    private static double lerp(double previous, double current, float delta) {
        return previous + (current - previous) * delta;
    }

    private void renderName(String name, double x, double y, double z, float yaw, float pitch, double distance) {
        C_23014920 font = client.f_21497584;
        int left = -font.m_09235706(name) / 2;
        float scale = (float) Math.max(.025, Math.sqrt(distance) / 400);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(x, y, z);
            GL11.glRotatef(-yaw, 0, 1, 0);
            GL11.glRotatef(pitch, 1, 0, 0);
            GL11.glScalef(-scale, -scale, scale);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            font.m_27673420(name, left, 0, 0x606060);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            font.m_27673420(name, left, 0, 0xffffff);
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    @Override public void chat(String text, int color) {
        if (messages.size() == 10) messages.removeLast();
        messages.addFirst(new Message(text, color));
    }

    public void renderChat() {
        if (client.f_21497584 == null) return;
        C_43718703 size = new C_43718703(client.f_31800787, client.f_74192110);
        int y = Game.integer(size, "f_37321290") - 46;
        for (Message message : messages) {
            if (!(client.f_70816363 instanceof InfdevChatScreen) && System.nanoTime() - message.time > 10_000_000_000L) continue;
            client.f_21497584.m_27673420(message.text, 4, y, message.color);
            y -= 10;
        }
    }

    public interface RendererAccess {
        void infdevDirty(int minX, int minY, int minZ, int maxX, int maxY, int maxZ);
    }

    private static final class Message {
        final String text;
        final int color;
        final long time = System.nanoTime();
        Message(String text, int color) { this.text = text; this.color = color; }
    }

    private static final class Provider {
        static final Field PROVIDER, CHUNKS;
        static final Constructor<?> KEY, CHUNK;
        static {
            try {
                PROVIDER = C_64041439.class.getDeclaredField("f_47410841");
                PROVIDER.setAccessible(true);
                Class<?> generator = PROVIDER.getType();
                CHUNKS = generator.getDeclaredField("f_76109668");
                CHUNKS.setAccessible(true);
                KEY = Class.forName("net.minecraft.unmapped.C_91782917").getDeclaredConstructor(generator,int.class,int.class);
                CHUNK = Class.forName("net.minecraft.unmapped.C_14917579").getDeclaredConstructor(generator,byte[].class);
                KEY.setAccessible(true);
                CHUNK.setAccessible(true);
            } catch (ReflectiveOperationException failure) {
                throw new ExceptionInInitializerError(failure);
            }
        }
    }
}





