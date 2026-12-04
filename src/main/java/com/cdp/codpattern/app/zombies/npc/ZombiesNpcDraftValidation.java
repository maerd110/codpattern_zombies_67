package com.cdp.codpattern.app.zombies.npc;

import com.cdp.codpattern.app.zombies.service.ZombiesStartupDiagnostics;
import com.google.gson.*;
import java.util.*;

/** Diagnose editable, incomplete graphs before reflective record construction obscures the location. */
public final class ZombiesNpcDraftValidation {
    private ZombiesNpcDraftValidation() {}
    public static final class Issue extends IllegalArgumentException {
        public final String map,npc,rule,node;
        private Issue(String map,String npc,String rule,String node,String reason){
            super(reason+"（"+(map.isBlank()?"":"关卡「"+map+"」 / ")+(npc.isBlank()?"未归属节点":"NPC "+npc)+(rule.isBlank()?"":" / "+rule)+(node.isBlank()?"":" / "+node)+"）");
            this.map=map;this.npc=npc;this.rule=rule;this.node=node;
        }
    }
    private static String text(JsonObject o,String key){return o!=null&&o.has(key)&&!o.get(key).isJsonNull()?o.get(key).getAsString():"";}
    private static List<JsonElement> list(JsonObject o,String key){return o!=null&&o.has(key)&&o.get(key).isJsonArray()?o.getAsJsonArray(key).asList():List.of();}
    private static JsonObject object(JsonObject o,String key){return o!=null&&o.has(key)&&o.get(key).isJsonObject()?o.getAsJsonObject(key):null;}
    private static Issue issue(String map,String npc,String rule,JsonObject node,String message){return new Issue(map,npc,rule,text(node,"id"),message);}
    public static ZombiesNpcConfig parse(JsonObject data){return parse("",data);}
    public static ZombiesNpcConfig parse(String map,JsonObject data){
        for(var value:list(data,"npcs")){
            var npc=value.getAsJsonObject();String id=text(npc,"id");int initials=0;
            for(var valueRule:list(npc,"rules")){
                var rule=valueRule.getAsJsonObject();String rid=text(rule,"id");
                if(text(rule,"trigger").equals("INITIAL")&&++initials>1)throw issue(map,id,rid,null,"这个 NPC 已有生成前初始化规则，请保留一条");
                checkTrigger(map,id,rule,text(rule,"trigger"));
                var graph=object(rule,"graph");var ids=new HashSet<String>();for(var n:list(graph,"nodes"))ids.add(text(n.getAsJsonObject(),"id"));
                for(var n:list(graph,"nodes")){
                    var node=n.getAsJsonObject();checkConditions(map,id,rid,node);
                    for(String p:ZombiesNpcGraphDraft.ports(node)){
                        if(ZombiesNpcGraphDraft.initializedEntry(node)&&ZombiesNpcGraphDraft.target(node,p).isBlank())continue;
                        String canonical=p.startsWith("option:")?p.substring(7):p.equals("onFalse")?"false":(text(node,"type").equals("BRANCH")||ZombiesNpcGraphDraft.initializedEntry(node))?"true":"done";
                        String target=ZombiesNpcGraphDraft.target(node,p);if(target.isBlank()&&list(node,"externalPorts").contains(new JsonPrimitive(canonical)))continue;
                        String label=p.startsWith("option:")?"选项「"+text(ZombiesNpcGraphDraft.portObject(node,p),"text")+"」":p.equals("onFalse")?"不满足":(text(node,"type").equals("BRANCH")||ZombiesNpcGraphDraft.initializedEntry(node))?"满足":"继续";
                        if(target.isBlank())throw issue(map,id,rid,node,"尚未连接「"+label+"」出口，请连接后续动作或结束节点");
                        if(!ids.contains(target))throw issue(map,id,rid,node,"「"+label+"」出口连接的节点已不存在："+target);
                    }
                }
                try{ZombiesNpcRepository.GSON.fromJson(rule,ZombiesNpcConfig.Rule.class);}catch(RuntimeException error){throw issue(map,id,rid,null,ZombiesStartupDiagnostics.reason(error));}
            }
        }
        for(var n:list(data,"looseNodes"))checkConditions(map,"","",n.getAsJsonObject());
        try{return ZombiesNpcRepository.GSON.fromJson(data,ZombiesNpcConfig.class);}catch(RuntimeException error){throw new IllegalArgumentException((map.isBlank()?"":"关卡「"+map+"」：")+ZombiesStartupDiagnostics.reason(error),error);}
    }
    private static void checkConditions(String map,String npc,String rule,JsonObject node){
        checkCondition(map,npc,rule,node,object(node,"condition"));
        for(var option:list(node,"options"))checkCondition(map,npc,rule,node,object(option.getAsJsonObject(),"condition"));
    }
    private static void checkCondition(String map,String npc,String rule,JsonObject node,JsonObject condition){
        int index=0;for(var value:list(condition,"tests")){index++;var test=value.getAsJsonObject();String kind=text(test,"kind");
            if(List.of("NPC_STATE","NPC_ALIVE","RULE_DONE","CAMPAIGN_STATE","CAMPAIGN_ITEM").contains(kind)&&text(test,"reference").isBlank())throw issue(map,npc,rule,node,"第 "+index+" 项条件尚未选择"+switch(kind){case "NPC_STATE","NPC_ALIVE"->"检查人物";case "RULE_DONE"->"前置规则";case "CAMPAIGN_STATE"->"重要节点";default->"剧情道具";}+"，请点击对应的选择按钮");
            if(kind.equals("NPC_STATE")&&!List.of("alive","dead","hidden").contains(text(test,"item")))throw issue(map,npc,rule,node,"第 "+index+" 项条件尚未选择存活、死亡或不出现状态");
        }
    }
    /** Validate a trigger change without altering or discarding the existing program. */
    public static void checkTrigger(String npc,JsonObject rule,String trigger){checkTrigger("",npc,rule,trigger);}
    private static void checkTrigger(String map,String npc,JsonObject rule,String trigger){
        if(!trigger.equals("INITIAL"))return;String rid=text(rule,"id");
        if(!text(rule,"minWave").isBlank()&&Double.parseDouble(text(rule,"minWave"))!=0||!list(rule,"openedBarriers").isEmpty()||!list(rule,"requires").isEmpty()||!text(rule,"requiredItem").isBlank())throw issue(map,npc,rid,null,"生成前初始化不能等待波次、屏障、交互物品或规则完成，请清除入口门槛");
        var graph=object(rule,"graph");
        if(graph==null){for(var a:list(rule,"actions"))if(!text(a.getAsJsonObject(),"kind").equals("NPC"))throw issue(map,npc,rid,null,"这条规则包含非 NPC 设置动作，不能改为生成前初始化；请保留原规则并另建初始化规则");return;}
        var entry=list(graph,"nodes").stream().map(JsonElement::getAsJsonObject).filter(n->text(n,"type").equals("ENTRY")).findFirst().orElse(null);
        if(ZombiesNpcGraphDraft.initializedEntry(entry)){
            for(var t:list(object(entry,"condition"),"tests"))if(!List.of("NPC_STATE","NPC_ALIVE","CAMPAIGN_STATE").contains(text(t.getAsJsonObject(),"kind")))throw issue(map,npc,rid,entry,"生成前入口请检查 NPC 状态或重要节点");
            for(var n:list(graph,"nodes")){var node=n.getAsJsonObject();if(List.of("CHOICE","INTERACT").contains(text(node,"type"))||List.of("GIVE_ITEM","TAKE_ITEM").contains(text(object(node,"action"),"kind")))throw issue(map,npc,rid,node,"生成后可以继续聊天、等待和地图动作；玩家选择、物品交收请放在玩家交互规则");}
            return;
        }
        for(var n:list(graph,"nodes")){var node=n.getAsJsonObject();String type=text(node,"type");
            if(!List.of("ENTRY","BRANCH","ACTION","END").contains(type)||type.equals("ACTION")&&!text(object(node,"action"),"kind").equals("NPC"))throw issue(map,npc,rid,node,"生成前初始化只支持条件分支、改变 NPC 设置和结束；聊天、等待及玩家选择请放在普通规则中");
            if(type.equals("END")&&text(node,"complete").equals("false"))throw issue(map,npc,rid,node,"生成前初始化的结束节点必须标记完成");
            for(var t:list(object(node,"condition"),"tests"))if(!List.of("NPC_STATE","NPC_ALIVE","CAMPAIGN_STATE").contains(text(t.getAsJsonObject(),"kind")))throw issue(map,npc,rid,node,"生成前分支只能检查 NPC 状态或重要节点，请修改检查类型");
        }
    }
}
