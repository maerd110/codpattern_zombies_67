package com.cdp.codpattern.app.zombies.campaign;

import com.cdp.codpattern.app.zombies.npc.*;
import com.cdp.codpattern.app.zombies.item.ZombiesRequiredItem;
import com.google.gson.*;

/** Resolve a visual item socket to the same validated item specification used by the original NPC interpreter. */
public final class CampaignItemBindings {
    private CampaignItemBindings(){}
    public static String specification(CampaignDefinition def,String id){var entry=def.items().stream().filter(e->e.id().equals(id)).findFirst().orElseThrow(()->new IllegalArgumentException("剧情道具不存在："+id));String spec=entry.item().isBlank()?entry.icon():entry.item();if(spec.isBlank())throw new IllegalArgumentException("请先设置剧情道具「"+entry.name()+"」的物品数据");var parsed=ZombiesRequiredItem.parse(spec);if(!parsed.valid()||parsed.stack().isEmpty())throw new IllegalArgumentException("剧情道具「"+entry.name()+"」的物品数据无效："+parsed.error());return parsed.normalized();}
    public static JsonObject compile(CampaignDefinition def,String map,JsonObject input){
        var output=input.deepCopy();
        for(var e:output.getAsJsonArray("npcs"))for(var r:e.getAsJsonObject().getAsJsonArray("rules")){var rule=r.getAsJsonObject();if(!rule.has("graph")||rule.get("graph").isJsonNull())continue;for(var n:ZombiesNpcGraphDraft.nodes(rule)){var node=n.getAsJsonObject();if(!node.has("condition")||node.get("condition").isJsonNull())continue;var tests=node.getAsJsonObject("condition").getAsJsonArray("tests");tests.asList().removeIf(t->t.getAsJsonObject().has("reference")&&t.getAsJsonObject().get("reference").getAsString().startsWith("item:"));}}
        var initialized=new java.util.HashSet<String>();
        for(var link:def.canvas().links())if(link.kind()==CampaignCanvas.LinkKind.ITEM&&def.chapter(CampaignCanvas.endpoint(link.to())[1]).map().equals(map)){
            var target=CampaignCanvas.endpoint(link.to());JsonObject rule=null,node=null;for(var e:output.getAsJsonArray("npcs")){var npc=e.getAsJsonObject();if(!npc.get("id").getAsString().equals(target[2]))continue;for(var r:npc.getAsJsonArray("rules"))if(r.getAsJsonObject().get("id").getAsString().equals(target[3])){rule=r.getAsJsonObject();if(rule.has("graph"))node=ZombiesNpcGraphDraft.find(rule,target[4]);}}
            if(node==null)throw new IllegalArgumentException("道具接口的目标节点已被删除："+link.to());String spec=specification(def,CampaignCanvas.endpoint(link.from())[1]);String type=node.get("type").getAsString();
            if(type.equals("ACTION")){var action=node.getAsJsonObject("action");String kind=action.get("kind").getAsString();if(!kind.equals("GIVE_ITEM")&&!kind.equals("TAKE_ITEM"))throw new IllegalArgumentException("此动作不能接入道具操作接口");action.addProperty("item",spec);action.addProperty("count",link.count());}
            else if(type.equals("BRANCH")||type.equals("AWAIT")){
                var condition=node.getAsJsonObject("condition");var tests=condition.getAsJsonArray("tests");
                if(initialized.add(link.to())&&tests.size()==1){var test=tests.get(0).getAsJsonObject();if(test.get("kind").getAsString().equals("WAVE")&&test.get("value").getAsInt()==1&&!test.get("negated").getAsBoolean())tests.remove(0);}
                var test=ZombiesNpcGraphDraft.test();test.addProperty("kind","CAMPAIGN_ITEM");test.addProperty("item",spec);test.addProperty("reference",link.from());test.addProperty("count",link.count());test.addProperty("negated",link.value().equals("absent"));tests.add(test);
            }else throw new IllegalArgumentException("道具判定接口需要连接条件分支或等待条件块");
        }
        for(var e:output.getAsJsonArray("npcs"))for(var r:e.getAsJsonObject().getAsJsonArray("rules")){var rule=r.getAsJsonObject();if(!rule.has("graph")||rule.get("graph").isJsonNull())continue;for(var n:ZombiesNpcGraphDraft.nodes(rule)){var node=n.getAsJsonObject();if(node.has("condition")&&!node.get("condition").isJsonNull()&&node.getAsJsonObject("condition").getAsJsonArray("tests").isEmpty())node.getAsJsonObject("condition").getAsJsonArray("tests").add(ZombiesNpcGraphDraft.test());}}
        return output;
    }
}
