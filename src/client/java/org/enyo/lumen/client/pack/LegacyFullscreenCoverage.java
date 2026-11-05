package org.enyo.lumen.client.pack;

import java.util.*;
import java.util.regex.Pattern;

/** A deliberately small proof over preprocessed tokens, not a heuristic for arbitrary GLSL.
 * The post bridge supplies the unit quad and fixed projection used by ftransform().
 * Everything outside this accepted subset keeps the preservation copy.
 */
final class LegacyFullscreenCoverage {
    private static final Pattern TOKEN=Pattern.compile("[A-Za-z_][A-Za-z_0-9]*|[0-9]+(?:\\.[0-9]*)?|\\S");
    private static final Set<String> CONTROL=Set.of("if","else","for","while","do","switch","return","discard");
    static boolean provesUnitQuad(String source){
        source=source.replaceAll("(?m)^\\s*#.*$","");
        var tokens=new ArrayList<String>();var matcher=TOKEN.matcher(source);while(matcher.find())tokens.add(matcher.group());
        if(Collections.frequency(tokens,"gl_Position")!=1)return false;
        // Helpers cannot modify the bridged position/projection or enable user clipping.
        for(String token:tokens)if(token.equals("gl_ClipDistance")||token.equals("gl_CullDistance")||token.equals("gl_ClipVertex")||token.equals("gl_ViewportIndex")||token.equals("gl_Layer")
                ||token.equals("gl_ModelViewProjectionMatrix")||token.equals("gl_ProjectionMatrix")||token.equals("gl_ModelViewMatrix")
                ||token.startsWith("lumen_legacy")||token.startsWith("lumen_gl_")||token.equals("lumen_postUV"))return false;
        int main=-1;
        for(int i=0;i+3<tokens.size();i++)if(tokens.get(i).equals("void")&&tokens.get(i+1).equals("main")&&tokens.get(i+2).equals("(")){
            if(main!=-1)return false;
            int end=i+3;if(tokens.get(end).equals("void"))end++;
            if(end+1>=tokens.size()||!tokens.get(end).equals(")")||!tokens.get(end+1).equals("{"))return false;
            main=end+1;
        }
        if(main<0)return false;
        int depth=1,position=-1,end=main+1;
        for(;end<tokens.size()&&depth>0;end++){
            String token=tokens.get(end);
            if(CONTROL.contains(token))return false;
            if(token.equals("{"))depth++;if(token.equals("}"))depth--;
            if(token.equals("gl_Position")){if(depth!=1)return false;position=end;}
        }
        if(depth!=0||position<0||!(tokens.get(position-1).equals("{")||tokens.get(position-1).equals(";")))return false;
        int semicolon=tokens.subList(position,end).indexOf(";");if(semicolon<0)return false;
        var statement=tokens.subList(position,position+semicolon+1);
        if(statement.equals(List.of("gl_Position","=","ftransform","(",")",";")))
            return Collections.frequency(tokens,"ftransform")==1&&!tokens.contains("gl_Vertex");
        // The other common canonical unit-quad projection, with exact representable constants.
        var normalized=new ArrayList<String>();for(String token:statement)normalized.add(switch(token){case "0.0"->"0";case "1.0"->"1";case "2.0"->"2";default->token;});
        return Collections.frequency(tokens,"gl_Vertex")==1&&!tokens.contains("ftransform")&&normalized.equals(List.of(
                "gl_Position","=","vec4","(","gl_Vertex",".","xy","*","2","-","1",",","0",",","1",")",";"));
    }
    private LegacyFullscreenCoverage() {}
}
