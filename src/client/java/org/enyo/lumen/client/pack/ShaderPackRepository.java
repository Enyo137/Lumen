package org.enyo.lumen.client.pack;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipFile;

public final class ShaderPackRepository {
    private static final int MAX_FILE_BYTES = 64 * 1024 * 1024;
    private final Path directory;
    private final LegacyProgramCache programCache;
    private record Cached(String fileName, long fingerprint, java.util.Map<String,String> options, String dimension) { }
    private final java.util.Map<Cached,NativeShaderPack> legacyCache = new java.util.LinkedHashMap<>();

    public ShaderPackRepository(Path directory) throws IOException {
        this.directory = directory.toAbsolutePath().normalize();
        Files.createDirectories(this.directory);
        programCache=new LegacyProgramCache(this.directory.getParent().resolve("cache/lumen/translated-v1"));
    }

    public List<String> list() throws IOException {
        try (var files = Files.list(directory)) {
            return files.filter(path -> Files.isDirectory(path) || isZip(path))
                    .map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    public NativeShaderPack load(String fileName) throws IOException {
        return load(fileName, java.util.Map.of());
    }

    public NativeShaderPack load(String fileName, java.util.Map<String, String> overrides) throws IOException {
        return load(fileName, overrides, "minecraft:overworld");
    }
    public synchronized NativeShaderPack load(String fileName, java.util.Map<String,String> overrides, String dimension) throws IOException {
        return loadCached(fileName, java.util.Map.copyOf(overrides), java.util.Objects.requireNonNull(dimension));
    }
    public synchronized void invalidate(String fileName) { legacyCache.keySet().removeIf(key -> key.fileName().equals(fileName)); }
    private NativeShaderPack loadCached(String fileName, java.util.Map<String, String> overrides, String dimension) throws IOException {
        if (fileName == null || fileName.isBlank() || fileName.equals(".") || fileName.equals("..")
                || fileName.contains("/") || fileName.contains("\\") || fileName.contains(":")) {
            throw new IOException("Select a pack name directly inside shaderpacks.");
        }
        Path pack = directory.resolve(fileName);
        if (!pack.toRealPath().startsWith(directory.toRealPath())) {
            throw new IOException("Pack resolves outside shaderpacks.");
        }
        long fingerprint = fingerprint(pack);
        Cached key = new Cached(fileName, fingerprint, overrides, dimension);
        var cached = legacyCache.get(key);
        if (cached != null) return cached;
        NativeShaderPack result = loadSource(fileName, pack, overrides, dimension);
        if (result.legacy() != null) {
            legacyCache.keySet().removeIf(old -> old.fileName().equals(fileName) && old.fingerprint() != fingerprint);
            if (legacyCache.size() >= 4) legacyCache.remove(legacyCache.keySet().iterator().next());
            legacyCache.put(key, result);
        }
        return result;
    }
    private static long fingerprint(Path pack) throws IOException {
        long hash = 1;
        if (Files.isDirectory(pack)) try (var files = Files.walk(pack, 32)) {
            for (Path file : files.sorted().toList()) {
                var info = Files.readAttributes(file, java.nio.file.attribute.BasicFileAttributes.class);
                hash = hash * 31 + file.hashCode(); hash = hash * 31 + info.lastModifiedTime().hashCode(); hash = hash * 31 + info.size();
            }
        } else { hash = Files.getLastModifiedTime(pack).hashCode() * 31L + Files.size(pack); }
        return hash;
    }
    private NativeShaderPack loadSource(String fileName, Path pack, java.util.Map<String,String> overrides, String dimension) throws IOException {
        if (Files.isDirectory(pack)) {
            Path root = pack.toRealPath();
            var available=new java.util.HashSet<String>();var links=new java.util.ArrayList<String>();
            try(var paths=Files.walk(root,32)){
                for(Path path:paths.toList()){
                    String relative=root.relativize(path).toString().replace('\\','/');
                    if(Files.isRegularFile(path))available.add(relative);
                    if(Files.isSymbolicLink(path))links.add(relative);
                }
            }
            return read(fileName, new SourceReader(){public byte[] read(String relative)throws IOException{
                validatePath(relative);

                if(!available.contains(relative)&&links.stream().noneMatch(link->relative.equals(link)||relative.startsWith(link+"/")))throw new java.io.FileNotFoundException("Missing pack file: "+relative);
                Path candidate=root.resolve(relative);
                if(!Files.isRegularFile(candidate))throw new java.io.FileNotFoundException("Missing pack file: "+relative);
                Path file = candidate.toRealPath();
                if (!file.startsWith(root)) throw new IOException("Shader resolves outside its pack.");
                try (InputStream stream = Files.newInputStream(file)) {
                    return readLimited(stream);
                }
            }
                @Override public boolean exists(String relative)throws IOException{
                    validatePath(relative);
                    if(available.contains(relative)&&links.stream().noneMatch(link->relative.equals(link)||relative.startsWith(link+"/")))return true;
                    if(links.stream().anyMatch(link->relative.equals(link)||relative.startsWith(link+"/")))return SourceReader.super.exists(relative);
                    return false;
                }
            }, overrides, dimension);
        }
        if (!isZip(pack)) throw new IOException("Pack must be a folder or .zip file.");
        try (ZipFile zip = new ZipFile(pack.toFile(), StandardCharsets.UTF_8)) {
            String prefix = zipPrefix(zip);
            return read(fileName, new SourceReader(){public byte[] read(String relative)throws IOException{
                validatePath(relative);
                var entry = zip.getEntry(prefix + relative);
                if (entry == null || entry.isDirectory()) throw new java.io.FileNotFoundException("Missing pack file: " + relative);
                try (InputStream stream = zip.getInputStream(entry)) {
                    return readLimited(stream);
                }
            }
                @Override public boolean exists(String relative)throws IOException{
                    validatePath(relative);
                    var entry=zip.getEntry(prefix+relative);
                    return entry!=null&&!entry.isDirectory();
                }
            }, overrides, dimension);
        }
    }
    private static boolean isLegacyShaderEntry(String path) {
        int slash = path.lastIndexOf('/');
        if (path.startsWith("._", slash + 1)) return false;
        for (var stage : LegacyShaderCompiler.Stage.values()) if (path.endsWith("." + stage.extension)) return true;
        return false;
    }
    private static String zipPrefix(ZipFile zip) throws IOException {
        if (zip.getEntry("lumen.json") != null || zip.stream().anyMatch(entry -> !entry.isDirectory() && entry.getName().startsWith("shaders/") && isLegacyShaderEntry(entry.getName()))) return "";
        var roots = new java.util.TreeSet<String>();
        zip.stream().filter(entry -> !entry.isDirectory()).forEach(entry -> {
            String path = entry.getName();
            if (path.startsWith("__MACOSX/")) return;
            if (path.endsWith("/lumen.json")) roots.add(path.substring(0, path.length() - "lumen.json".length()));
            else {
                int shaders = path.indexOf("/shaders/");
                if (shaders >= 0 && isLegacyShaderEntry(path)) roots.add(path.substring(0, shaders + 1));
            }
        });
        if (roots.isEmpty()) return "";
        if (roots.size() != 1) throw new IOException("ZIP contains multiple shaderpack roots; select one pack per ZIP.");
        String prefix = roots.first(); validatePath(prefix.substring(0, prefix.length() - 1)); return prefix;
    }

    private NativeShaderPack read(String fileName, SourceReader reader, java.util.Map<String, String> overrides, String dimension) throws IOException {

        var files=new java.util.HashMap<String,byte[]>();var missing=new java.util.HashSet<String>();
        SourceReader snapshot=new SourceReader(){public byte[] read(String path)throws IOException{
            validatePath(path);
            if(missing.contains(path))throw new java.io.FileNotFoundException("Missing pack file: "+path);
            var bytes=files.get(path);if(bytes!=null)return bytes;
            try{bytes=reader.read(path);files.put(path,bytes);return bytes;}
            catch(java.nio.file.NoSuchFileException|java.io.FileNotFoundException absent){missing.add(path);throw absent;}
        }
            @Override public boolean exists(String path)throws IOException{
                validatePath(path);
                if(missing.contains(path))return false;
                if(files.containsKey(path))return true;
                if(!reader.exists(path)){missing.add(path);return false;}
                return true;
            }
        };
        if (!snapshot.exists("lumen.json")) return LegacyPack.load(fileName, new SourceReader(){
            public byte[] read(String path)throws IOException{return snapshot.read("shaders/"+path);}
            @Override public boolean exists(String path)throws IOException{return snapshot.exists("shaders/"+path);}
        }, overrides, dimension,programCache);
        return NativePackManifest.parse(fileName, snapshot, overrides);
    }

    static String path(JsonObject pass, String field) throws IOException {
        String value = pass.get(field).getAsString();
        validatePath(value);
        return value;
    }

    static void validatePath(String value) throws IOException {
        if (value.isBlank() || value.startsWith("/") || value.contains("\\") || value.contains(":")
                || List.of(value.split("/", -1)).stream().anyMatch(part -> part.equals("..") || part.equals(".") || part.isEmpty())) {
            throw new IOException("Invalid shader path: " + value);
        }
    }

    private static byte[] readLimited(InputStream stream) throws IOException {
        byte[] bytes = stream.readNBytes(MAX_FILE_BYTES + 1);
        if (bytes.length > MAX_FILE_BYTES) throw new IOException("Pack asset exceeds 64 MiB.");
        return bytes;
    }

    private static boolean isZip(Path path) {
        return Files.isRegularFile(path) && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip");
    }

    @FunctionalInterface
    interface SourceReader {
        byte[] read(String path) throws IOException;
        default boolean exists(String path) throws IOException {
            try { read(path); return true; }
            catch (java.nio.file.NoSuchFileException | java.io.FileNotFoundException missing) { return false; }
        }
        default String text(String path) throws IOException {
            byte[] bytes = read(path);
            if (bytes.length > 1024 * 1024) throw new IOException("Shader/manifest exceeds 1 MiB: " + path);
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }
}
