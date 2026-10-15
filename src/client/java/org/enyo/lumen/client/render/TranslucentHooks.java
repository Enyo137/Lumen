package org.enyo.lumen.client.render;

import org.enyo.lumen.client.LumenShaderManager;

/** Draw replay remains on the render thread and never leaks into shadow/opaque draws. */
public final class TranslucentHooks {
    private static int mode;
    private static int layer;
    private static boolean translucentGroup;
    private TranslucentHooks() { }
    public static boolean surface() { return mode==2; }
    public static boolean active() { return mode!=0; }
    public static int layer(){return layer;}
    public static boolean translucentGroup(){return translucentGroup;}
    public static void draw(Runnable original,boolean translucent) {
        boolean previous=translucentGroup;translucentGroup=translucent;
        try{drawPass(original,translucent);}finally{translucentGroup=previous;}
    }
    private static void drawPass(Runnable original,boolean translucent) {
        var manager=LumenShaderManager.INSTANCE;
        if(!translucent||mode!=0||ShadowRenderer.drawing!=null||manager==null||!manager.translucentEnabled()) {original.run();return;}
        try {
            mode=1;original.run();
            if(manager.translucentSurfaceEnabled()) {mode=2;int count=manager.activeRenderer().surfaceLayerCount();for(layer=0;layer<count;layer++)original.run();}
        }finally{mode=0;layer=0;}
    }
}
