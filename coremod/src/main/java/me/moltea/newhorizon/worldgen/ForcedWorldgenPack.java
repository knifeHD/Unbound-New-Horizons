package me.moltea.newhorizon.worldgen;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;

/**
 * coremod 内置最高优先级数据包，通过 MIXIN 追加到 ResourceManager 的 pack 列表末尾。
 *
 * <p>只覆盖火星/月球世界生成的 51 个 JSON，专门解决 {@code mod/unbound_pack}
 * 在数据包顺序中排在 {@code mod/kubejs} 之后、把 KubeJS 覆盖全部吃掉的问题。
 * 不触碰配方、战利品表、群系标签、方块注册表，老存档已生成区块完全不受影响。
 */
public final class ForcedWorldgenPack implements PackResources {

    public static final ForcedWorldgenPack INSTANCE = new ForcedWorldgenPack();
    private static final String PREFIX = "/forced_worldgen/";
    private static final List<String> FILES = loadFileList();

    private ForcedWorldgenPack() {
    }

    public static int fileCount() {
        return FILES.size();
    }

    private static List<String> loadFileList() {
        List<String> list = new ArrayList<>();
        try (InputStream in = ForcedWorldgenPack.class.getResourceAsStream(PREFIX + "FILELIST.txt")) {
            if (in != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (!line.isBlank()) {
                            list.add(line.trim());
                        }
                    }
                }
            }
        } catch (IOException ignored) {
        }
        return List.copyOf(list);
    }

    private static IoSupplier<InputStream> supplier(String rel) {
        return () -> {
            InputStream in = ForcedWorldgenPack.class.getResourceAsStream(PREFIX + rel);
            if (in == null) {
                throw new IOException("forced_worldgen missing: " + rel);
            }
            return in;
        };
    }

    @Override
    public IoSupplier<InputStream> getRootResource(String... parts) {
        return null;
    }

    @Override
    public IoSupplier<InputStream> getResource(PackType type, ResourceLocation location) {
        String ns = location.getNamespace();
        if (type != PackType.SERVER_DATA || (!ns.equals("unbound") && !ns.equals("new_horizoncore"))) {
            return null;
        }
        String rel = "data/" + ns + "/" + location.getPath() + ".json";
        if (!FILES.contains(rel)) {
            rel = "data/" + ns + "/" + location.getPath();
        }
        return FILES.contains(rel) ? supplier(rel) : null;
    }

    @Override
    public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
        if (type != PackType.SERVER_DATA || (!namespace.equals("unbound") && !namespace.equals("new_horizoncore"))) {
            return;
        }
        // 必须带尾部斜杠：否则查询 "worldgen/noise" 会把 "worldgen/noise_settings/..." 也匹配进来
        String prefix = path == null || path.isEmpty()
                ? "data/" + namespace + "/"
                : "data/" + namespace + "/" + path.replaceAll("/+$", "") + "/";
        for (String rel : FILES) {
            if (!rel.startsWith(prefix)) {
                continue;
            }
            if (!rel.endsWith(".json")) {
                continue;
            }
            String sub = rel.substring(("data/" + namespace + "/").length());
            ResourceLocation id = ResourceLocation.tryBuild(namespace, sub);
            if (id != null) {
                output.accept(id, supplier(rel));
            }
        }
    }

    @Override
    public Set<String> getNamespaces(PackType type) {
        return type == PackType.SERVER_DATA ? Set.of("unbound", "new_horizoncore") : Set.of();
    }

    @Override
    public <T> T getMetadataSection(net.minecraft.server.packs.metadata.MetadataSectionSerializer<T> serializer) {
        return null;
    }

    @Override
    public PackLocationInfo location() {
        return new PackLocationInfo("new_horizoncore:forced_worldgen",
                Component.literal("NH Forced Worldgen"), PackSource.BUILT_IN, Optional.empty());
    }

    @Override
    public void close() {
    }
}
