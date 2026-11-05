package org.enyo.lumen.client.pack;

import java.util.*;
import java.util.function.ToDoubleFunction;

/** Custom scalar, vector and matrix expressions, evaluated lazily with std140 packing. */
public final class LegacyExpressions {
    @FunctionalInterface private interface Node { double value(Frame frame); }
    private final Map<String,Node> definitions=new TreeMap<>();
    private final Set<String> uniforms=new TreeSet<>();
    private final Map<String,String> types=new TreeMap<>();
    private final Map<String,String> definitionTypes=new HashMap<>();
    private final Map<String,Integer> vectorSizes=new HashMap<>();
    private final Map<String,String> declaredTypes=new HashMap<>();
    private record SmoothKey(String expression,int id){}
    private final Map<SmoothKey,Double> smoothed=new HashMap<>();
    private final List<Reference> references=new ArrayList<>();
    private final Map<String,Integer> slots=new HashMap<>();
    private Node[] nodes;
    private String[] names;
    private String[] kinds;
    private Frame reusableFrame;
    private final class Reference implements Node {
        private String name;
        private int slot=-1;
        Reference(String name){this.name=name;references.add(this);}
        void bind(){
            int dot=name.lastIndexOf('.');
            if(dot>0&&vectorSizes.containsKey(name.substring(0,dot))){
                String component=name.substring(dot+1);
                if(component.length()==1){int index="rgba".indexOf(component.charAt(0));if(index<0)index="0123".indexOf(component.charAt(0));if(index>=0)name=name.substring(0,dot+1)+"xyzw".charAt(index);}
            }
            slot=slots.getOrDefault(name,-1);
        }
        public double value(Frame frame){return slot<0?frame.inputs.applyAsDouble(name):frame.resolve(slot);}
    }
    public LegacyExpressions(Map<String,String> properties){
        properties.forEach((key,value)->{if(key.startsWith("uniform.")||key.startsWith("variable.")){String[] parts=key.split("\\.",3);if(parts.length==3)declaredTypes.put(parts[2],parts[1]);}});
        for(var entry:properties.entrySet()){
            String key=entry.getKey();if(!key.startsWith("uniform.")&&!key.startsWith("variable."))continue;
            String[] parts=key.split("\\.",3);if(parts.length!=3||!Set.of("float","int","bool","vec2","vec3","vec4","ivec2","ivec3","ivec4","mat2","mat3","mat4").contains(parts[1]))throw new IllegalArgumentException("Unsupported custom uniform type: "+key);
            if(!parts[2].matches("[A-Za-z_][A-Za-z0-9_]*"))throw new IllegalArgumentException("Invalid custom expression name: "+parts[2]);
            if(parts[1].startsWith("mat")){
                int size=parts[1].charAt(3)-'0';
                var components=matrixComponents(entry.getValue(),parts[1],size);
                for(int column=0;column<size;column++)for(int row=0;row<size;row++){
                    String name=parts[2]+"."+column+"."+row;definitionTypes.put(name,"float");
                    if(definitions.put(name,new Parser(components.get(column*size+row)).parse())!=null)throw new IllegalArgumentException("Duplicate custom expression: "+name);
                    if(parts[0].equals("uniform"))uniforms.add(name);
                }
            }else if(parts[1].contains("vec")){
                int count=parts[1].charAt(parts[1].length()-1)-'0';vectorSizes.put(parts[2],count);
                var components=components(entry.getValue(),parts[1],count);
                for(int i=0;i<count;i++){
                    String name=parts[2]+"."+"xyzw".charAt(i);definitionTypes.put(name,parts[1].startsWith("i")?"int":"float");
                    if(definitions.put(name,new Parser(components.get(i)).parse())!=null)throw new IllegalArgumentException("Duplicate custom expression: "+name);
                    if(parts[0].equals("uniform"))uniforms.add(name);
                }
            }else{
                definitionTypes.put(parts[2],parts[1]);
                if(definitions.put(parts[2],new Parser(entry.getValue()).parse())!=null)throw new IllegalArgumentException("Duplicate custom expression: "+parts[2]);
                if(parts[0].equals("uniform"))uniforms.add(parts[2]);
            }
            if(parts[0].equals("uniform"))types.put(parts[2],parts[1]);
        }
        names=definitions.keySet().toArray(String[]::new);nodes=new Node[names.length];kinds=new String[names.length];
        for(int i=0;i<names.length;i++){slots.put(names[i],i);nodes[i]=definitions.get(names[i]);kinds[i]=definitionTypes.get(names[i]);}
        references.forEach(Reference::bind);
        reusableFrame=new Frame(null,0);
    }
    public Map<String,String> types(){return Collections.unmodifiableMap(types);}
    /** Conservative external dependency set; includes lazy branches without evaluating them. */
    public Set<String> externalInputs(){var result=new HashSet<String>();for(var reference:references)if(reference.slot<0)result.add(reference.name);return Set.copyOf(result);}
    private static List<String> arguments(String body){
        var result=new ArrayList<String>();int depth=0,first=0;
        for(int i=0;i<body.length();i++){char c=body.charAt(i);if(c=='(')depth++;if(c==')')depth--;if(c==','&&depth==0){result.add(body.substring(first,i).strip());first=i+1;}}
        result.add(body.substring(first).strip());return result;
    }
    private List<String> matrixComponents(String expression,String type,int size){
        expression=expression.strip();
        var constructor=java.util.regex.Pattern.compile("^"+type+"\\s*\\((.*)\\)$",java.util.regex.Pattern.DOTALL).matcher(expression);
        if(!constructor.matches()){
            if(!expression.matches("[A-Za-z_][A-Za-z0-9_]*"))throw new IllegalArgumentException("Invalid matrix expression: "+expression);
            var result=new ArrayList<String>();for(int c=0;c<size;c++)for(int r=0;r<size;r++)result.add(expression+"."+c+"."+r);return result;
        }
        var args=arguments(constructor.group(1));
        if(args.size()==1){
            String argument=args.getFirst();String sourceType=declaredTypes.get(argument);
            if(sourceType==null&&Set.of("gbufferModelView","gbufferModelViewInverse","gbufferProjection","gbufferProjectionInverse","gbufferPreviousModelView","gbufferPreviousProjection","shadowModelView","shadowModelViewInverse","shadowProjection","shadowProjectionInverse").contains(argument))sourceType="mat4";
            if(sourceType!=null&&sourceType.startsWith("mat")){
                int sourceSize=sourceType.charAt(3)-'0';var result=new ArrayList<String>();
                for(int c=0;c<size;c++)for(int r=0;r<size;r++)result.add(c<sourceSize&&r<sourceSize?argument+"."+c+"."+r:c==r?"1":"0");return result;
            }
            var result=new ArrayList<String>();for(int c=0;c<size;c++)for(int r=0;r<size;r++)result.add(c==r?args.getFirst():"0");return result;
        }
        if(args.size()==size&&args.stream().allMatch(arg->arg.matches("(?s)vec"+size+"\\s*\\(.*\\)")||("vec"+size).equals(declaredTypes.get(arg)))){
            var result=new ArrayList<String>();for(String column:args)result.addAll(components(column,"vec"+size,size));return result;
        }
        if(args.size()!=size*size)throw new IllegalArgumentException("Invalid matrix constructor: "+expression);
        return args;
    }
    private List<String> components(String expression,String type,int count){
        if(expression.strip().matches("[+-]?[0-9.]+"))throw new IllegalArgumentException("Expected a vector expression: "+expression);
        var result=new ArrayList<String>();for(int i=0;i<count;i++)result.add(expressionComponent(expression,i,0));return result;
    }
    private String expressionComponent(String expression,int component,int depth){
        if(depth>32)throw new IllegalArgumentException("Vector expression is too deeply nested");
        var constructor=java.util.regex.Pattern.compile("\\b[i]?vec([234])\\s*\\(").matcher(expression);
        var output=new StringBuilder();int cursor=0;
        while(constructor.find(cursor)){
            output.append(expression,cursor,constructor.start());int end=constructor.end(),nesting=1;
            while(end<expression.length()&&nesting>0){char c=expression.charAt(end++);if(c=='(')nesting++;if(c==')')nesting--;}
            if(nesting!=0)throw new IllegalArgumentException("Unclosed vector constructor");
            var args=arguments(expression.substring(constructor.end(),end-1));int size=Integer.parseInt(constructor.group(1));
            if(args.size()!=1&&args.size()!=size)throw new IllegalArgumentException("Invalid vector constructor: "+expression);
            output.append('(').append(expressionComponent(args.get(args.size()==1?0:component),component,depth+1)).append(')');cursor=end;
        }
        output.append(expression.substring(cursor));
        var identifiers=java.util.regex.Pattern.compile("\\b[A-Za-z_]\\w*(?:\\.[xyzwrgbastpq])?").matcher(output);
        var scalar=new StringBuffer();while(identifiers.find()){
            String name=identifiers.group(),type=declaredTypes.get(name);
            boolean vector=type!=null&&type.contains("vec")||Set.of("cameraPosition","previousCameraPosition","cameraPositionFract","previousCameraPositionFract","cameraPositionInt","previousCameraPositionInt","sunPosition","moonPosition","upPosition","shadowLightPosition","skyColor","fogColor","eyePosition","playerPosition","relativeEyePosition").contains(name);
            identifiers.appendReplacement(scalar,java.util.regex.Matcher.quoteReplacement(vector?name+"."+"xyzw".charAt(component):name));
        }identifiers.appendTail(scalar);return scalar.toString();
    }
    // The uniform layout is fixed once the constructor has parsed every declaration.
    private Map<String,Integer> offsets;
    private int byteSize=-1;
    private String[] componentKeys;
    private int[] componentOffsets;
    private char[] componentKinds;
    private int[] componentSlots,uniformSlots;
    public Map<String,Integer> offsets(){
        if(offsets!=null)return offsets;
        var result=new LinkedHashMap<String,Integer>();int offset=0;
        for(var entry:types.entrySet()){
            if(entry.getValue().startsWith("mat")){offset=(offset+15)&-16;result.put(entry.getKey(),offset);offset+=(entry.getValue().charAt(3)-'0')*16;continue;}
            int count=entry.getValue().contains("vec")?entry.getValue().charAt(entry.getValue().length()-1)-'0':1;
            int align=count==1?4:count==2?8:16;offset=(offset+align-1)&-align;result.put(entry.getKey(),offset);offset+=count*4;
        }return offsets=Collections.unmodifiableMap(result);
    }
    public int byteSize(){
        if(byteSize>=0)return byteSize;
        int end=0;var offsets=offsets();for(var entry:types.entrySet()){int bytes=entry.getValue().startsWith("mat")?(entry.getValue().charAt(3)-'0')*16:(entry.getValue().contains("vec")?entry.getValue().charAt(entry.getValue().length()-1)-'0':1)*4;end=Math.max(end,offsets.get(entry.getKey())+bytes);}
        return byteSize=Math.max(16,(end+15)&-16);
    }
    /** Std140 placement of every scalar component, resolved once instead of per frame. */
    private void layoutComponents(){
        var keys=new ArrayList<String>();var placement=new ArrayList<Integer>();var kinds=new StringBuilder();var offsets=offsets();
        types.forEach((name,type)->{
            int offset=offsets.get(name);
            if(type.startsWith("mat")){
                int size=type.charAt(3)-'0';for(int c=0;c<size;c++)for(int r=0;r<size;r++){keys.add(name+"."+c+"."+r);placement.add(offset+c*16+r*4);kinds.append('f');}
            }else if(type.contains("vec")){
                int size=type.charAt(type.length()-1)-'0';for(int i=0;i<size;i++){keys.add(name+"."+"xyzw".charAt(i));placement.add(offset+i*4);kinds.append(type.startsWith("i")?'i':'f');}
            }else{keys.add(name);placement.add(offset);kinds.append(switch(type){case "float"->'f';case "int"->'i';case "bool"->'b';default->throw new IllegalArgumentException(type);});}
        });
        componentOffsets=placement.stream().mapToInt(Integer::intValue).toArray();componentKinds=kinds.toString().toCharArray();componentKeys=keys.toArray(String[]::new);
        componentSlots=keys.stream().mapToInt(slots::get).toArray();uniformSlots=uniforms.stream().mapToInt(slots::get).toArray();
    }
    public void write(java.nio.ByteBuffer data,Map<String,Double> values){
        if(componentKeys==null)layoutComponents();
        int size=byteSize();data.clear();for(int i=0;i<size;i++)data.put(i,(byte)0);
        for(int i=0;i<componentKeys.length;i++){
            double value=values.get(componentKeys[i]);int offset=componentOffsets[i];
            switch(componentKinds[i]){case 'f'->data.putFloat(offset,(float)value);case 'i'->data.putInt(offset,(int)value);default->data.putInt(offset,value==0?0:1);}
        }
        data.position(0).limit(size);
    }
    public String declaration(){
        if(types.isEmpty())return "";
        var result=new StringBuilder("layout(std140) uniform LumenCustom {\n");
        types.forEach((name,type)->result.append("    ").append(type).append(" lumenCustom_").append(name).append(";\n"));
        return result.append("};\n").toString();
    }
    public Map<String,Double> evaluate(ToDoubleFunction<String> inputs,double delta,boolean reset){
        if(reset)smoothed.clear();var frame=new Frame(inputs,Math.max(0,delta));var result=new TreeMap<String,Double>();
        for(String uniform:uniforms)result.put(uniform,frame.resolve(uniform));return Collections.unmodifiableMap(result);
    }
    /** Render-thread evaluator: lazy indexed dependencies, with no result map or boxed values. */
    public void evaluateAndWrite(java.nio.ByteBuffer data,ToDoubleFunction<String> inputs,double delta,boolean reset){
        if(reset)smoothed.clear();
        var frame=reusableFrame;frame.inputs=inputs;frame.delta=Math.max(0,delta);frame.depth=0;
        Arrays.fill(frame.states,(byte)0);
        try {
        if(componentKeys==null)layoutComponents();
        int size=byteSize();data.clear();for(int i=0;i<size;i++)data.put(i,(byte)0);
        // Keep the same alphabetical evaluation order as evaluate(), including stateful calls.
        for(int slot:uniformSlots)frame.resolve(slot);
        for(int i=0;i<componentKeys.length;i++){
            double value=frame.results[componentSlots[i]];int offset=componentOffsets[i];
            switch(componentKinds[i]){case 'f'->data.putFloat(offset,(float)value);case 'i'->data.putInt(offset,(int)value);default->data.putInt(offset,value==0?0:1);}
        }
        data.position(0).limit(size);
        } finally { frame.inputs=null; }
    }
    private final class Frame {
        private ToDoubleFunction<String> inputs;
        private double delta;
        private final double[] results=new double[names.length];
        private final byte[] states=new byte[names.length];
        private int depth;
        private String expression;
        Frame(ToDoubleFunction<String> inputs,double delta){this.inputs=inputs;this.delta=delta;}
        double resolve(String name){
            int dot=name.lastIndexOf('.');if(dot>0&&vectorSizes.containsKey(name.substring(0,dot))){String component=name.substring(dot+1);if(component.length()==1){int index="rgba".indexOf(component.charAt(0));if(index<0)index="0123".indexOf(component.charAt(0));if(index>=0)name=name.substring(0,dot+1)+"xyzw".charAt(index);}}
            Integer slot=slots.get(name);return slot==null?inputs.applyAsDouble(name):resolve(slot);
        }
        double resolve(int slot){
            String name=names[slot];
            if(states[slot]==2)return results[slot];
            if(states[slot]==1)throw new IllegalArgumentException("Custom expression cycle: "+name);
            if(++depth>64)throw new IllegalArgumentException("Custom expression dependency nesting is too deep: "+name);
            states[slot]=1;var node=nodes[slot];
            String previous=expression;expression=name;
            // Iris forwards IEEE floating-point values, including intermediate
            // infinities from projected positions, without disabling the pack.
            try{double value=node.value(this);
                value=switch(kinds[slot]){case "int"->(int)value;case "bool"->truth(value)?1:0;default->value;};
                results[slot]=value;states[slot]=2;return value;}
            finally{expression=previous;depth--;if(states[slot]==1)states[slot]=0;}
        }
        double smooth(double id,double target,double up,double down){
            var key=new SmoothKey(expression,(int)id);var old=smoothed.get(key);double value;
            double half=old!=null&&target<old?down:up;
            if(old==null||half<=0)value=target;
            // Iris's expression smooth() uses one tenth of the supplied fade as its half-life.
            else value=old+(target-old)*-Math.expm1(-Math.log(2)*delta/(half*.1));
            smoothed.put(key,value);return value;
        }
    }
    private static boolean truth(double value){return value!=0;}
    private final class Parser {
        private final String source;
        private int position,nodes,depth;
        Parser(String source){if(source.length()>16384)throw new IllegalArgumentException("Custom expression is too long");this.source=source;}
        Node parse(){Node node=expression(0);space();if(position!=source.length())throw error("Unexpected token");return node;}
        private IllegalArgumentException error(String message){return new IllegalArgumentException(message+" at "+position+" in "+source);}
        private Node count(Node node){if(++nodes>2048)throw error("Expression is too complex");return node;}
        private void space(){while(position<source.length()&&Character.isWhitespace(source.charAt(position)))position++;}
        private boolean take(String text){space();if(source.startsWith(text,position)){position+=text.length();return true;}return false;}
        private Node expression(int minimum){
            if(++depth>64)throw error("Expression nesting is too deep");
            try{
                Node left=atom();
                while(true){space();String op=null;int precedence=-1;
                    for(String candidate:List.of("||","&&","==","!=","<=",">=","<",">","+","-","*","/","%"))if(source.startsWith(candidate,position)){op=candidate;precedence=switch(candidate){case "||"->0;case "&&"->1;case "==","!="->2;case "<",">","<=",">="->3;case "+","-"->4;default->5;};break;}
                    if(op==null||precedence<minimum)break;
                    position+=op.length();Node a=left,b=expression(precedence+1);String operation=op;
                    left=count(binary(operation,a,b));
                }return left;
            }finally{depth--;}
        }
        /** Operators are bound while parsing, so evaluation never dispatches on operator text. */
        private static Node binary(String operation,Node a,Node b){
            return switch(operation){
                case "||"->f->truth(a.value(f))||truth(b.value(f))?1:0;case "&&"->f->truth(a.value(f))&&truth(b.value(f))?1:0;
                case "=="->f->a.value(f)==b.value(f)?1:0;case "!="->f->a.value(f)!=b.value(f)?1:0;
                case "<="->f->a.value(f)<=b.value(f)?1:0;case ">="->f->a.value(f)>=b.value(f)?1:0;
                case "<"->f->a.value(f)<b.value(f)?1:0;case ">"->f->a.value(f)>b.value(f)?1:0;
                case "+"->f->a.value(f)+b.value(f);case "-"->f->a.value(f)-b.value(f);case "*"->f->a.value(f)*b.value(f);
                case "/"->f->a.value(f)/b.value(f);default->f->a.value(f)%b.value(f);
            };
        }
        private Node atom(){
            space();if(take("!")){Node node=expression(6);return count(f->truth(node.value(f))?0:1);}if(take("-")){Node node=expression(6);return count(f->-node.value(f));}if(take("+"))return expression(6);
            if(take("(")){Node node=expression(0);if(!take(")"))throw error("Expected )");return node;}
            space();int start=position;
            if(position<source.length()&&(Character.isDigit(source.charAt(position))||source.charAt(position)=='.')){
                while(position<source.length()&&(Character.isDigit(source.charAt(position))||source.charAt(position)=='.'))position++;
                if(position<source.length()&&(source.charAt(position)=='e'||source.charAt(position)=='E')){position++;if(position<source.length()&&(source.charAt(position)=='+'||source.charAt(position)=='-'))position++;while(position<source.length()&&Character.isDigit(source.charAt(position)))position++;}
                double value;try{value=Double.parseDouble(source.substring(start,position));}catch(NumberFormatException e){throw error("Invalid number");}return count(f->value);
            }
            while(position<source.length()&&(Character.isLetterOrDigit(source.charAt(position))||source.charAt(position)=='_'||source.charAt(position)=='.'))position++;
            if(position==start)throw error("Expected expression");String name=source.substring(start,position);
            if(name.equals("true"))return count(f->1);if(name.equals("false"))return count(f->0);
            if(name.equals("pi"))return count(f->Math.PI);
            if(!take("("))return count(new Reference(name));
            var args=new ArrayList<Node>();if(!take(")")){do{args.add(expression(0));}while(take(","));if(!take(")"))throw error("Expected )");}
            validate(name,args.size());
            if(name.equals("smooth")&&args.size()<4){
                int id=-start-1;
                return count(f->{double up=args.size()>1?args.get(1).value(f):1,down=args.size()>2?args.get(2).value(f):up;return f.smooth(id,args.getFirst().value(f),up,down);});
            }
            return count(call(name,args));
        }
        private void validate(String name,int count){
            int expected=switch(name){case "random"->0;case "sin","cos","tan","asin","acos","atan","abs","floor","ceil","round","sqrt","exp","log","frac","signum","radians","degrees","float","int","bool","exp2","log2"->1;case "min","max","pow","mod","fmod","atan2","edge"->2;case "clamp","mix","smoothstep","equals","between"->3;case "smooth","if","in"->-1;default->throw error("Unknown expression function "+name);};
            if(expected>=0&&expected!=count||name.equals("smooth")&&(count<1||count>4)||name.equals("if")&&(count<3||(count&1)==0)||name.equals("in")&&count<2)throw error("Invalid arguments for "+name);
        }
        /** Functions are bound to their argument nodes while parsing; arguments still evaluate left to right. */
        private static Node call(String name,List<Node> args){
            if(name.equals("random"))return f->Math.random();
            var nodes=args.toArray(Node[]::new);
            if(name.equals("if"))return f->{for(int i=0;i<nodes.length-1;i+=2)if(truth(nodes[i].value(f)))return nodes[i+1].value(f);return nodes[nodes.length-1].value(f);};
            Node a=nodes[0];
            if(name.equals("in"))return f->{double value=a.value(f);for(int i=1;i<nodes.length;i++)if(value==nodes[i].value(f))return 1;return 0;};
            if(nodes.length==1)return switch(name){
                case "sin"->f->Math.sin(a.value(f));case "cos"->f->Math.cos(a.value(f));case "tan"->f->Math.tan(a.value(f));case "asin"->f->Math.asin(a.value(f));case "acos"->f->Math.acos(a.value(f));case "atan"->f->Math.atan(a.value(f));
                case "abs"->f->Math.abs(a.value(f));case "floor"->f->Math.floor(a.value(f));case "ceil"->f->Math.ceil(a.value(f));case "round"->f->Math.round(a.value(f));
                case "float"->f->a.value(f);case "int"->f->(int)a.value(f);case "bool"->f->truth(a.value(f))?1:0;case "exp2"->f->Math.pow(2,a.value(f));case "log2"->f->Math.log(a.value(f))/Math.log(2);
                case "sqrt"->f->Math.sqrt(a.value(f));case "exp"->f->Math.exp(a.value(f));case "log"->f->Math.log(a.value(f));case "frac"->f->{double x=a.value(f);return x-Math.floor(x);};case "signum"->f->Math.signum(a.value(f));
                case "radians"->f->Math.toRadians(a.value(f));case "degrees"->f->Math.toDegrees(a.value(f));
                default->throw new IllegalArgumentException(name);
            };
            Node b=nodes[1];
            if(nodes.length==2)return switch(name){
                case "edge"->f->{double x=a.value(f),y=b.value(f);return y<x?0:1;};
                case "min"->f->{double x=a.value(f);return Math.min(x,b.value(f));};case "max"->f->{double x=a.value(f);return Math.max(x,b.value(f));};
                case "pow"->f->{double x=a.value(f);return Math.pow(x,b.value(f));};case "mod","fmod"->f->{double x=a.value(f),y=b.value(f);return x-y*Math.floor(x/y);};
                case "atan2"->f->{double y=a.value(f);return Math.atan2(y,b.value(f));};
                default->throw new IllegalArgumentException(name);
            };
            Node c=nodes[2];
            return switch(name){
                case "between"->f->{double x=a.value(f),low=b.value(f),high=c.value(f);return x>=low&&x<=high?1:0;};
                case "clamp"->f->{double x=a.value(f),low=b.value(f);return Math.clamp(x,low,c.value(f));};
                case "mix"->f->{double x=a.value(f),y=b.value(f),t=c.value(f);return x*(1-t)+y*t;};
                case "smoothstep"->f->{double e0=a.value(f),e1=b.value(f),x=c.value(f);double t=Math.clamp((x-e0)/(e1-e0),0,1);return t*t*(3-2*t);};
                case "equals"->f->{double x=a.value(f),y=b.value(f);return Math.abs(x-y)<=c.value(f)?1:0;};
                case "smooth"->{Node d=nodes[3];yield f->{double id=a.value(f),target=b.value(f),up=c.value(f);return f.smooth(id,target,up,d.value(f));};}
                default->throw new IllegalArgumentException(name);
            };
        }
    }
}
