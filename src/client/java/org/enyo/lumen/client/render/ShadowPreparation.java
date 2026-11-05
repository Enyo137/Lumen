package org.enyo.lumen.client.render;

/** Reuse is confined to one shadow operation and one unchanged Sodium owner/epoch. */
final class ShadowPreparation {
    private Object owner;
    private long revision;
    boolean reusable(Object current,long epoch){return owner!=null&&owner==current&&revision==epoch;}
    void prepared(Object current,long epoch){owner=current;revision=epoch;}
    void finish(){owner=null;}
}
