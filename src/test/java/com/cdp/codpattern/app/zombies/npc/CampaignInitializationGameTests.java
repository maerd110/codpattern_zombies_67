package com.cdp.codpattern.app.zombies.npc;

import com.cdp.codpattern.app.zombies.campaign.*;
import com.cdp.codpattern.app.zombies.model.ZombiesGamePhase;
import com.cdp.codpattern.app.zombies.scenario.*;
import com.google.gson.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.*;
import java.nio.file.*;
import java.util.*;
import static com.cdp.codpattern.app.zombies.npc.ZombiesNpcGraph.*;

@GameTestHolder("codpattern_npc")
@PrefixGameTestTemplate(false)
public final class CampaignInitializationGameTests {
    private static Node node(String id,Type type,String next){return new Node(id,type,0,0,null,null,0,next,"");}
    private static ZombiesNpcConfig.Action patch(Boolean alive,Boolean present){return new ZombiesNpcConfig.Action(ZombiesNpcConfig.Kind.NPC,null,new ZombiesNpcConfig.Appearance(null,null,null,alive,null,null,null,null,null,null,null,present),null,null,0,null,null,0);}
    private static Node action(String id,ZombiesNpcConfig.Action action,String next){return new Node(id,Type.ACTION,210,0,action,null,0,next,"");}
    private static ZombiesNpcConfig.Npc npc(BlockPos pos,String id,boolean alive,Boolean present,List<ZombiesNpcConfig.Rule> rules){return new ZombiesNpcConfig.Npc(id,new ZombiesNpcConfig.Appearance(id,null,ZombiesNpcConfig.Pose.STANDING,alive,new ZombiesNpcConfig.Position(pos.getX(),pos.getY(),pos.getZ(),0),true,null,null,null,null,null,present),"",rules,0);}
    private static ZombiesNpcConfig.Rule rule(String id,ZombiesNpcConfig.Trigger trigger,List<Node> nodes){return new ZombiesNpcConfig.Rule(id,trigger,0,List.of(),false,List.of(),List.of(),0,"",1,new ZombiesNpcGraph(nodes));}
    private static JsonObject definition(CampaignGameTests.Fixture f){var d=CampaignStore.GSON.toJsonTree(CampaignStore.definition(f.server)).getAsJsonObject();d.getAsJsonArray("events").asList().clear();return d;}
    private static ZombiesNpcEntity entity(CampaignGameTests.Fixture f,boolean second,String name){var map=second?f.b:f.a;return map.getServerLevel().getEntitiesOfClass(ZombiesNpcEntity.class,new AABB(map.getMapArea().pos1(),map.getMapArea().pos2()).inflate(4)).stream().filter(e->e.getName().getString().equals(name)).findFirst().orElse(null);}
    private static void interact(CampaignGameTests.Fixture f){var e=Objects.requireNonNull(entity(f,false,"guide"));f.owner.moveTo(e.getX(),e.getY(),e.getZ());f.a.npcRuntime().interact(f.owner,"guide",e);}

    @GameTest(template="empty",batch="campaign",timeoutTicks=100)
    public static void priorDeathControlsPresenceBeforeSpawnAndCheckpointResume(GameTestHelper h)throws Exception{
        for(boolean kill:List.of(true,false))try(var f=new CampaignGameTests.Fixture(h)){
            var first=new ZombiesNpcConfig(1,List.of(npc(f.a.getMapArea().pos1().offset(2,1,2),"guide",true,true,List.of(rule("flow",ZombiesNpcConfig.Trigger.INTERACT,List.of(node("entry",Type.ENTRY,"change"),action("change",patch(kill?false:true,null),"end"),node("end",Type.END,"")))))));
            var condition=new Condition(Match.ALL,List.of(new Test(TestKind.NPC_STATE,0,"dead",1,"actor:elder_actor",false)));
            var init=rule("initial",ZombiesNpcConfig.Trigger.INITIAL,List.of(node("entry",Type.ENTRY,"check"),new Node("check",Type.BRANCH,210,0,null,condition,0,"hide","show"),action("hide",patch(null,false),"end"),action("show",patch(true,true),"end"),node("end",Type.END,"")));
            var second=new ZombiesNpcConfig(1,List.of(npc(f.b.getMapArea().pos1().offset(2,1,2),"guide",true,true,List.of(init)),npc(f.b.getMapArea().pos1().offset(4,1,2),"corpse",false,true,List.of())));
            ZombiesNpcRepository.save(ZombiesNpcRepository.path(f.server,f.a.getMapName()),first);ZombiesNpcRepository.save(ZombiesNpcRepository.path(f.server,f.b.getMapName()),second);
            var d=definition(f);d.getAsJsonArray("actors").add(CampaignStore.GSON.toJsonTree(new CampaignDefinition.Entry("elder_actor","第一关老人","")));var bindings=new JsonObject();bindings.addProperty("guide","elder_actor");d.getAsJsonArray("campaigns").get(0).getAsJsonObject().getAsJsonArray("chapters").get(0).getAsJsonObject().add("actors",bindings);var def=CampaignDefinition.parseDraft(d);CampaignService.validate(f.owner,def);CampaignStore.atomic(f.definition,CampaignStore.GSON.toJson(def));
            f.join(f.a,f.owner);CampaignRuntime.launch(f.owner,"story","",-1);f.a.phase=ZombiesGamePhase.WAVE_ACTIVE;interact(f);h.assertTrue(CampaignRuntime.actorState(f.a,"elder_actor").equals(kill?"dead":"alive"),"native NPC change records death before canvas can reapply old life state");
            f.a.phase=ZombiesGamePhase.VICTORY;CampaignRuntime.victory(f.a);CampaignRuntime.next(f.owner);CampaignRuntime.drain(f.server);
            h.assertTrue(CampaignRuntime.session(f.b)!=null,"chapter transition starts second map");h.assertTrue((entity(f,true,"guide")==null)==kill,"initial branch publishes no entity at all on dead route, and a live entity on saved route");h.assertTrue(entity(f,true,"corpse")!=null&&!entity(f,true,"corpse").storyAlive(),"dead corpse remains distinct from absent NPC");
            var session=CampaignRuntime.session(f.b);String save=CampaignRuntime.str(session.saves.get(f.owner.getUUID()),"id");h.assertTrue(f.b.npcRuntime().isRuleComplete("guide.initial"),"initialization completes before chapter-start checkpoint");CampaignRuntime.end(f.owner);CampaignRuntime.launch(f.owner,"story",save,-1);h.assertTrue((entity(f,true,"guide")==null)==kill,"checkpoint resume restores presence before publishing entities");
            f.b.npcRuntime().campaignActor("guide","hidden");h.assertTrue(entity(f,true,"guide")==null,"runtime hide removes entity instead of leaving an invisible collider");f.b.npcRuntime().campaignActor("guide","dead");h.assertTrue(entity(f,true,"guide")!=null&&!entity(f,true,"guide").storyAlive(),"hidden-to-dead creates a corpse with retained appearance");
        }
        h.succeed();
    }

    @GameTest(template="empty",batch="campaign",timeoutTicks=100)
    public static void mapEventWaitsForActionCompletionAndGatesFollowingNpc(GameTestHelper h)throws Exception{try(var f=new CampaignGameTests.Fixture(h)){
        var program=new ZombiesNpcConfig(1,List.of(npc(f.a.getMapArea().pos1().offset(2,1,2),"guide",true,true,List.of(rule("flow",ZombiesNpcConfig.Trigger.INTERACT,List.of(node("entry",Type.ENTRY,"change"),action("change",patch(true,null),"end"),node("end",Type.END,"")))))));
        ZombiesNpcRepository.save(ZombiesNpcRepository.path(f.server,f.a.getMapName()),program);ZombiesNpcRepository.save(ZombiesNpcRepository.path(f.server,f.b.getMapName()),ZombiesNpcConfig.empty());
        BlockPos pos=f.a.getMapArea().pos1().offset(4,1,4);h.getLevel().setBlock(pos,Blocks.GLASS.defaultBlockState(),2);
        var event=new ZombiesScenarioConfig.MapEvent("open","打开道路",true,1,"",List.of(new ZombiesScenarioConfig.Region(pos,pos,"minecraft:stone")),null,null);var scenario=new ZombiesScenarioConfig(1,null,List.of(),List.of(),List.of(event));ZombiesScenarioRepository.save(ZombiesScenarioRepository.path(f.server,f.a.getMapName()),scenario);
        var d=definition(f);d.add("canvas",CampaignStore.GSON.toJsonTree(new CampaignCanvas(List.of(new CampaignCanvas.Link("gate",CampaignCanvas.node("a","guide","flow","change"),"done",CampaignCanvas.mapEvent("a","open"),CampaignCanvas.LinkKind.REQUIRE,"",1,false),new CampaignCanvas.Link("after",CampaignCanvas.mapEvent("a","open"),"done",CampaignCanvas.node("a","guide","flow","end"),CampaignCanvas.LinkKind.REQUIRE,"",1,false)),List.of(),Map.of(),List.of(),List.of())));var def=CampaignDefinition.parseDraft(d);CampaignService.validate(f.owner,def);CampaignStore.atomic(f.definition,CampaignStore.GSON.toJson(def));
        f.join(f.a,f.owner);CampaignRuntime.launch(f.owner,"story","",-1);f.a.phase=ZombiesGamePhase.WAVE_ACTIVE;f.a.scenarioRuntime().start(scenario);f.a.scenarioRuntime().trigger("open");h.assertTrue(h.getLevel().getBlockState(pos).is(Blocks.GLASS)&&!f.a.scenarioRuntime().completed("open"),"unsatisfied prerequisite blocks manual and automatic event execution");
        interact(f);h.assertTrue(!f.a.npcRuntime().isRuleComplete("guide.flow"),"normal continuation independently waits for actual map event completion");f.a.scenarioRuntime().trigger("open");h.assertTrue(h.getLevel().getBlockState(pos).is(Blocks.STONE)&&f.a.scenarioRuntime().completed("open"),"action completion unlocks original scene event interpreter");h.assertTrue(CampaignCanvasRuntime.ready(f.a,CampaignCanvas.node("a","guide","flow","end"),f.owner),"map event completion is usable as an NPC prerequisite");f.a.scenarioRuntime().trigger("open");h.assertTrue(f.a.scenarioRuntime().completed("open"),"one-shot event cannot repeat");
    }h.succeed();}

    @GameTest(template="empty",batch="campaign",timeoutTicks=100)
    public static void workspaceSavesScenarioAndNpcAtomicallyAndRejectsStaleScenario(GameTestHelper h)throws Exception{try(var f=new CampaignGameTests.Fixture(h)){
        var d=definition(f);CampaignStore.atomic(f.definition,d.toString());f.owner.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(com.cdp.codpattern.app.zombies.bootstrap.ZombiesItemRegister.ZOMBIES_DEPLOY_TOOL.get()));
        var loaded=CampaignCanvasService.perform(f.owner,"canvas_load","{}");h.assertTrue(!loaded.has("error"),"load workspace: "+loaded);var row=loaded.getAsJsonObject("maps").getAsJsonObject(f.a.getMapName());var events=row.getAsJsonObject("scenario").getAsJsonArray("events");events.add(CampaignStore.GSON.toJsonTree(new ZombiesScenarioConfig.MapEvent("weather","下雨",true,0,"",List.of(),ZombiesScenarioConfig.Weather.RAIN,null)));row.getAsJsonObject("config").getAsJsonArray("npcs").add(CampaignStore.GSON.toJsonTree(npc(f.a.getMapArea().pos1().offset(2,1,2),"eventguide",true,true,List.of(rule("flow",ZombiesNpcConfig.Trigger.INTERACT,List.of(node("entry",Type.ENTRY,"event"),action("event",new ZombiesNpcConfig.Action(ZombiesNpcConfig.Kind.MAP_EVENT,null,null,"weather",null,0,null,null,0),"end"),node("end",Type.END,"")))))));var q=new JsonObject();q.add("config",loaded.get("config"));q.add("maps",loaded.get("maps"));q.add("revision",loaded.get("revision"));var saved=CampaignCanvasService.perform(f.owner,"canvas_save",q.toString());h.assertTrue(!saved.has("error"),"NPC/scenario/campaign atomic save: "+saved);h.assertTrue(ZombiesScenarioRepository.load(ZombiesScenarioRepository.path(f.server,f.a.getMapName())).events().get(0).id().equals("weather"),"event draft reaches original scenario repository");
        var savedRow=saved.getAsJsonObject("maps").getAsJsonObject(f.a.getMapName());savedRow.getAsJsonObject("config").getAsJsonArray("npcs").add(CampaignStore.GSON.toJsonTree(npc(f.a.getMapArea().pos1().offset(2,1,2),"newguide",true,true,List.of())));var stale=new JsonObject();stale.add("config",saved.get("config"));stale.add("maps",saved.get("maps"));stale.add("revision",saved.get("revision"));ZombiesScenarioRepository.save(ZombiesScenarioRepository.path(f.server,f.a.getMapName()),ZombiesScenarioConfig.empty());var npcPath=ZombiesNpcRepository.path(f.server,f.a.getMapName());String before=Files.exists(npcPath)?Files.readString(npcPath):"";var failed=CampaignCanvasService.perform(f.owner,"canvas_save",stale.toString());h.assertTrue(failed.has("error")&&failed.get("error").getAsString().contains("保存版本已变化"),"stale event edit is rejected with named map: "+failed);h.assertTrue((Files.exists(npcPath)?Files.readString(npcPath):"").equals(before),"failed scenario revision check cannot partially save NPC changes");
    }h.succeed();}
}
