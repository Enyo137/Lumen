package org.enyo.lumen.client.render;

public enum GeometryStage {
    ENTITY("entity", 1), BLOCK_ENTITY("blockEntity", 2), HAND("hand", 3), PARTICLE("particles",4), CLOUD("clouds",5), WEATHER("weather",6),
    GLINT("glint",7), DAMAGED_BLOCK("damagedBlock",8), EYES("eyes",9), BEACON("beaconBeam",10), LIGHTNING("lightning",11),
    ENTITY_TRANSLUCENT("entityTranslucent",12), BLOCK_ENTITY_TRANSLUCENT("blockEntityTranslucent",13), HAND_TRANSLUCENT("handTranslucent",14), DISTANT("distantTerrain",15), SKY_BASIC("skyBasic",16), SKY_TEXTURED("skyTextured",17),
    ITEM("item",18),PARTICLE_TRANSLUCENT("particlesTranslucent",19),LINE("lines",20),ENTITY_GLOWING("entityGlowing",21);
    public final String key;
    public final int id;
    GeometryStage(String key, int id) { this.key = key; this.id = id; }
}
