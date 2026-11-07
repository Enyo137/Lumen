package org.enyo.lumen.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.Properties;

public final class LumenSettings {
    private final Path file;
    private String selectedPack = "";
    private Properties values = new Properties();

    public LumenSettings(Path file) throws IOException {
        this.file = file;
        if (Files.exists(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                values.load(reader);
            }
            selectedPack = values.getProperty("shaderPack", "");
        }
    }

    /** A saved on/off setting. */
    public boolean flag(String key, boolean fallback) { return Boolean.parseBoolean(values.getProperty(key, Boolean.toString(fallback))); }
    /** A saved whole-number setting, clamped to its range. */
    public int number(String key, int fallback, int min, int max) {
        try { return Math.clamp(Integer.parseInt(values.getProperty(key, Integer.toString(fallback)).trim()), min, max); }
        catch (NumberFormatException ignored) { return fallback; }
    }
    public void set(String key, Object value) throws IOException {
        Properties properties = copy(); properties.setProperty(key, String.valueOf(value)); save(properties);
    }

    public boolean vegetationCoverage(){return Boolean.parseBoolean(values.getProperty("vegetationCoverage","true"));}
    public int smallPlantDistance(){
        try{int distance=Integer.parseInt(values.getProperty("smallPlantDistance","0"));return distance==0?0:Math.clamp(distance,48,256);}catch(NumberFormatException ignored){return 0;}
    }
    public void setVegetation(boolean coverage,int distance)throws IOException {
        Properties properties=copy();properties.setProperty("vegetationCoverage",Boolean.toString(coverage));
        properties.setProperty("smallPlantDistance",Integer.toString(distance==0?0:Math.clamp(distance,48,256)));save(properties);
    }
    /** Player rendering (crowd optimisations); all default to on. */
    public boolean playerInstancing(){return Boolean.parseBoolean(values.getProperty("playerInstancing","true"));}
    public boolean playerGlDedup(){return Boolean.parseBoolean(values.getProperty("playerGlStateDedup","true"));}
    public boolean playerAttributeCache(){return Boolean.parseBoolean(values.getProperty("playerNameTagCache","true"));}
    public void setPlayerRendering(boolean instancing,boolean glDedup,boolean attributeCache)throws IOException {
        Properties properties=copy();
        properties.setProperty("playerInstancing",Boolean.toString(instancing));
        properties.setProperty("playerGlStateDedup",Boolean.toString(glDedup));
        properties.setProperty("playerNameTagCache",Boolean.toString(attributeCache));
        save(properties);
    }
    /** Instanced players hide the see-through name tags behind them; default on. */
    public boolean playerNameTagOcclusion(){return Boolean.parseBoolean(values.getProperty("playerNameTagOcclusion","true"));}
    public void setPlayerNameTagOcclusion(boolean occlusion)throws IOException {
        Properties properties=copy();properties.setProperty("playerNameTagOcclusion",Boolean.toString(occlusion));save(properties);
    }
    /** Crowd level of detail with more than 100 players in view; default on. */
    public boolean playerCrowdLod(){return Boolean.parseBoolean(values.getProperty("playerCrowdLod","true"));}
    public void setPlayerCrowdLod(boolean lod)throws IOException {
        Properties properties=copy();properties.setProperty("playerCrowdLod",Boolean.toString(lod));save(properties);
    }
    /** Players hidden behind other players in a crowd are frozen or not drawn (crowd occlusion); default on. */
    public boolean playerCrowdOcclusion(){return Boolean.parseBoolean(values.getProperty("playerCrowdOcclusion","true"));}
    public void setPlayerCrowdOcclusion(boolean occlusion)throws IOException {
        Properties properties=copy();properties.setProperty("playerCrowdOcclusion",Boolean.toString(occlusion));save(properties);
    }
    public String selectedPack() { return selectedPack; }
    public String lastSelectedPack() { return values.getProperty("lastShaderPack", selectedPack); }

    public void select(String pack) throws IOException {
        Properties properties = copy();
        properties.setProperty("shaderPack", pack);
        if (!pack.isBlank()) properties.setProperty("lastShaderPack", pack);
        else if (!selectedPack.isBlank()) properties.setProperty("lastShaderPack", selectedPack);
        save(properties);
        selectedPack = pack;
    }

    /** When set, only the current dimension is compiled up front; others compile on entry. */
    public boolean singleDimension() { return Boolean.parseBoolean(values.getProperty("singleDimension", "false")); }
    public void setSingleDimension(boolean enabled) throws IOException {
        Properties properties = copy();
        properties.setProperty("singleDimension", Boolean.toString(enabled));
        save(properties);
    }

    public java.util.Map<String, String> options(String pack) {
        String prefix = prefix(pack);
        var result = new java.util.LinkedHashMap<String, String>();
        for (String key : values.stringPropertyNames()) if (key.startsWith(prefix)) result.put(key.substring(prefix.length()), values.getProperty(key));
        return result;
    }

    public void setOptions(String pack, java.util.Map<String, String> options) throws IOException {
        Properties properties = copy();
        String prefix = prefix(pack);
        properties.stringPropertyNames().stream().filter(key -> key.startsWith(prefix)).toList().forEach(properties::remove);
        options.forEach((key, value) -> properties.setProperty(prefix + key, value));
        save(properties);
    }

    private String prefix(String pack) { return "option." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(pack.getBytes(java.nio.charset.StandardCharsets.UTF_8)) + "."; }
    private Properties copy() { Properties properties = new Properties(); properties.putAll(values); return properties; }

    private void save(Properties properties) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "lumen-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary)) {
                properties.store(writer, "Lumen: empty shaderPack disables shaders; use a folder or ZIP name.");
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        values = properties;
    }
}
