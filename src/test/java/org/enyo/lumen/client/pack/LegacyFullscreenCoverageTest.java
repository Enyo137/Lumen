package org.enyo.lumen.client.pack;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegacyFullscreenCoverageTest {
    private boolean proven(String source)throws Exception{return "true".equals(LegacyShaderCompiler.translate("composite.vsh",source,LegacyShaderCompiler.Stage.VERTEX).directives().get("lumen.fullscreenUnitQuad"));}
    @Test void acceptsOnlyCanonicalUnconditionalProjection()throws Exception{
        assertTrue(proven("varying vec2 uv;void main(){uv=gl_MultiTexCoord0.xy;gl_Position=ftransform();}"));
        assertTrue(proven("void main(void){gl_Position=vec4(gl_Vertex.xy*2.0-1.0,0,1);}"));
        assertTrue(proven("#define POSITION ftransform()\nvoid main(){gl_Position=POSITION;}"));
    }
    @Test void rejectsPartialCoverageAndHiddenPositionMutation()throws Exception{
        for(String source:List.of(
                "void main(){gl_Position=ftransform();gl_Position.x*=0.5;}",
                "void main(){gl_Position=vec4(gl_Vertex.xy-1.0,0,1);}",
                "uniform bool b;void main(){if(b)return;gl_Position=ftransform();}",
                "uniform bool b;void main(){if(b)gl_Position=ftransform();}",
                "void mutate(){gl_Position.x=0;}void main(){gl_Position=ftransform();mutate();}",
                "void main(){gl_Position=ftransform();gl_ClipDistance[0]=-1;}",
                "void main(){gl_Position=ftransform();gl_CullDistance[0]=-1;}",
                "void main(){gl_Position=ftransform();gl_ViewportIndex=1;}",
                "void main(){gl_Position=gl_ModelViewProjectionMatrix*gl_Vertex;}"))assertFalse(proven(source),source);
    }
}
