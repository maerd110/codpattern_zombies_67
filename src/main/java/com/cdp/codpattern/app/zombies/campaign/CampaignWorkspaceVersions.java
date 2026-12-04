package com.cdp.codpattern.app.zombies.campaign;

import com.google.gson.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** One trusted authoring baseline per player; merge unrelated edits without discarding either working copy. */
public final class CampaignWorkspaceVersions {
    private CampaignWorkspaceVersions(){}
    private record Base(String token,JsonObject reply){}
    private static final Map<MinecraftServer,Map<UUID,Base>> BASES=new WeakHashMap<>();
    public static void stamp(JsonObject reply){reply.addProperty("workspace",UUID.randomUUID().toString());}
    public static void remember(ServerPlayer player,JsonObject reply){var cache=BASES.computeIfAbsent(player.getServer(),s->new LinkedHashMap<>());cache.put(player.getUUID(),new Base(reply.get("workspace").getAsString(),reply.deepCopy()));while(cache.size()>64)cache.remove(cache.keySet().iterator().next());}
    public static JsonObject resolve(ServerPlayer player,String token,String section,String map,String revision,Object current,JsonObject proposed){
        if(CampaignStore.revision(current).equals(revision))return proposed;
        var base=BASES.getOrDefault(player.getServer(),Map.of()).get(player.getUUID());
        String label=section.equals("config")?"战役配置":section.equals("npcs")?"NPC 配置「"+map+"」":"地图事件「"+map+"」";
        if(base==null||!base.token().equals(token))throw new IllegalArgumentException(label+"的保存版本已变化，可能来自同一账号的另一页面；当前草稿保留，请同步后再保存");
        var row=section.equals("config")?base.reply():base.reply().getAsJsonObject("maps").getAsJsonObject(map);
        String dataKey=section.equals("scenario")?"scenario":"config",revisionKey=section.equals("scenario")?"scenarioRevision":"revision";
        if(row==null||!row.get(revisionKey).getAsString().equals(revision))throw new IllegalArgumentException(label+"的编辑基线已变化，当前草稿保留，请重新读取该页面");
        return merge(row.get(dataKey),CampaignStore.GSON.toJsonTree(current),proposed,label).getAsJsonObject();
    }
    public static JsonElement merge(JsonElement base,JsonElement current,JsonElement proposed,String path){
        base=base==null?JsonNull.INSTANCE:base;current=current==null?JsonNull.INSTANCE:current;proposed=proposed==null?JsonNull.INSTANCE:proposed;
        if(proposed.equals(base))return current.deepCopy();if(current.equals(base)||current.equals(proposed))return proposed.deepCopy();
        if(base.isJsonObject()&&current.isJsonObject()&&proposed.isJsonObject()){
            var out=new JsonObject();var keys=new LinkedHashSet<String>();keys.addAll(current.getAsJsonObject().keySet());keys.addAll(proposed.getAsJsonObject().keySet());keys.addAll(base.getAsJsonObject().keySet());
            for(String k:keys){var v=merge(base.getAsJsonObject().get(k),current.getAsJsonObject().get(k),proposed.getAsJsonObject().get(k),path+" / "+k);if(!v.isJsonNull())out.add(k,v);}return out;
        }
        if(base.isJsonArray()&&current.isJsonArray()&&proposed.isJsonArray()){
            String identity=identity(base.getAsJsonArray(),current.getAsJsonArray(),proposed.getAsJsonArray());
            if(identity!=null){var b=index(base.getAsJsonArray(),identity);var c=index(current.getAsJsonArray(),identity);var p=index(proposed.getAsJsonArray(),identity);var shared=new HashSet<>(b.keySet());shared.retainAll(c.keySet());shared.retainAll(p.keySet());var bo=b.keySet().stream().filter(shared::contains).toList();var co=c.keySet().stream().filter(shared::contains).toList();var po=p.keySet().stream().filter(shared::contains).toList();if(!bo.equals(co)&&!bo.equals(po)&&!co.equals(po))throw conflict(path+" / 排列顺序");var order=new LinkedHashSet<String>();if(bo.equals(co)) {order.addAll(p.keySet());order.addAll(c.keySet());}else{order.addAll(c.keySet());order.addAll(p.keySet());}order.addAll(b.keySet());var out=new JsonArray();for(String k:order){var v=merge(b.get(k),c.get(k),p.get(k),path+" / "+k);if(!v.isJsonNull())out.add(v);}return out;}
        }
        throw conflict(path);
    }
    private static IllegalArgumentException conflict(String path){return new IllegalArgumentException("同一项内容在两个页面中有不同修改："+path+"。当前草稿保留，未覆盖任何配置；请核对这项内容后同步。");}
    private static String identity(JsonArray... arrays){for(String key:List.of("id","actor")){boolean valid=true,nonempty=false;for(var array:arrays){var seen=new HashSet<String>();for(var e:array){nonempty=true;if(!e.isJsonObject()||!e.getAsJsonObject().has(key)||!e.getAsJsonObject().get(key).isJsonPrimitive()||!seen.add(e.getAsJsonObject().get(key).getAsString())){valid=false;break;}}if(!valid)break;}if(valid&&nonempty)return key;}return null;}
    private static Map<String,JsonElement> index(JsonArray array,String key){var out=new LinkedHashMap<String,JsonElement>();array.forEach(e->out.put(e.getAsJsonObject().get(key).getAsString(),e));return out;}
}
