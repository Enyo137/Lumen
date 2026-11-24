package org.enyo.lumen.client.render;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;

/** Resolves original blockstate, item and entity mappings against installed registries. */
public final class LegacyMaterialMap {
    public record Selector(String block,Map<String,Set<String>> properties){
        public Selector{properties=Map.copyOf(properties);}
        public static Selector parse(String text){
            boolean tag=text.startsWith("%");if(tag)text=text.substring(1);
            String[] parts=text.split(":");int start=parts.length>1&&!parts[1].contains("=")?2:1;
            String block=start==2?parts[0]+":"+parts[1]:"minecraft:"+parts[0];
            if(Identifier.tryParse(block)==null)throw new IllegalArgumentException("Invalid original block identifier: "+text);
            var properties=new LinkedHashMap<String,Set<String>>();
            for(int i=start;i<parts.length;i++){
                String[] pair=parts[i].split("=",-1);
                if(pair.length!=2||pair[0].isBlank()||pair[1].isBlank()||properties.put(pair[0],Set.of(pair[1].split(",")))!=null)throw new IllegalArgumentException("Invalid original block selector: "+text);
            }
            return new Selector((tag?"%":"")+block,properties);
        }
    }
    /** Packs are re-read per dimension and on reload; one warning per pack typo per session is enough. */
    private static final Set<String> WARNED=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private record Rule(Selector selector,int id){}
    private record TagRule(Identifier tag,int id){}
    private final List<TagRule> itemTags=new ArrayList<>(),entityTags=new ArrayList<>();
    private final Map<BlockState,Integer> states=new IdentityHashMap<>();
    private final Map<String,Integer> items=new HashMap<>(),entities=new HashMap<>();
    public LegacyMaterialMap(Map<String,String> properties){
        var rules=new ArrayList<Rule>();
        for(var entry:new TreeMap<>(properties).entrySet()){
            String key=entry.getKey();if(!key.startsWith("legacy."))continue;
            String[] kind=key.split("\\.");if(kind.length!=3)continue;
            int id=Integer.parseInt(kind[2]);if(id<0||id>=65535)throw new IllegalArgumentException("Original material ID exceeds packed range: "+id);
            for(String selector:entry.getValue().strip().split("\\s+")){
                if(selector.isBlank())continue;
                if(kind[1].equals("block")){
                    try{rules.add(new Rule(Selector.parse(selector),id));}
                    catch(IllegalArgumentException e){if(WARNED.add("block "+key+" "+selector))org.enyo.lumen.client.LumenClient.LOGGER.warn("Ignoring invalid original block mapping {}: {}",key,selector);}
                }
                else if(kind[1].equals("entity")||kind[1].equals("item")){
                    // Optional mod mappings can contain obsolete or malformed identifiers.
                    // Iris ignores these entries rather than rejecting the entire pack.
                    boolean tag=selector.startsWith("%");String name=tag?selector.substring(1):selector;
                    try{var identifier=Identifier.tryParse(name);if(identifier==null)throw new IllegalArgumentException(selector);
                        if(tag)(kind[1].equals("entity")?entityTags:itemTags).add(new TagRule(identifier,id));
                        else (kind[1].equals("entity")?entities:items).put(identifier.toString(),id);}
                    catch(IllegalArgumentException e){if(WARNED.add(kind[1]+" "+key+" "+selector))org.enyo.lumen.client.LumenClient.LOGGER.warn("Ignoring invalid original {} mapping {}: {}",kind[1],key,selector);}
                }
            }
        }
        // Tags resolve to concrete IDs once; exact names keep priority, like state rules over tags.
        for(var rule:itemTags){
            var tag=net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,rule.tag());
            for(var item:BuiltInRegistries.ITEM)if(item.builtInRegistryHolder().is(tag))items.putIfAbsent(BuiltInRegistries.ITEM.getKey(item).toString(),rule.id());
        }
        for(var rule:entityTags){
            var tag=net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE,rule.tag());
            for(var type:BuiltInRegistries.ENTITY_TYPE)if(type.builtInRegistryHolder().is(tag))entities.putIfAbsent(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString(),rule.id());
        }
        // State-specific rules take priority over rules that classify the whole block.
        rules.sort(Comparator.comparingInt((Rule rule)->rule.selector.block().startsWith("%")?0:1)
            .thenComparingInt(rule->rule.selector.properties().size()));
        for(var rule:rules){
            if(rule.selector.block().startsWith("%")){
                var tag=net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK,Identifier.parse(rule.selector.block().substring(1)));
                for(var block:BuiltInRegistries.BLOCK)for(var state:block.getStateDefinition().getPossibleStates())
                    if(state.is(tag)&&matches(state,rule.selector))states.put(state,rule.id);
                continue;
            }
            var id=Identifier.parse(rule.selector.block());var block=BuiltInRegistries.BLOCK.getValue(id);
            if(block==null||!BuiltInRegistries.BLOCK.getKey(block).equals(id))continue;
            for(var state:block.getStateDefinition().getPossibleStates())if(matches(state,rule.selector))states.put(state,rule.id);
        }
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    private static boolean matches(BlockState state,Selector selector){
        for(var entry:selector.properties.entrySet()){
            var property=state.getBlock().getStateDefinition().getProperty(entry.getKey());
            if(property==null||!entry.getValue().contains(((net.minecraft.world.level.block.state.properties.Property)property).getName(state.getValue(property))))return false;
        }return true;
    }
    public int block(BlockState state){return states.getOrDefault(state,-1);}
    public int item(Identifier id){return items.getOrDefault(id.toString(),-1);}
    public int entity(Identifier id){return entities.getOrDefault(id.toString(),-1);}
    public Set<Integer> renderedIds(){var result=new HashSet<>(states.values());result.addAll(items.values());result.addAll(entities.values());result.add(-1);return result;}
}
