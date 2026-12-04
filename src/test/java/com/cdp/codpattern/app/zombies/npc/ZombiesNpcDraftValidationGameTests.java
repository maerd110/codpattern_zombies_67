package com.cdp.codpattern.app.zombies.npc;

import com.cdp.codpattern.app.zombies.campaign.*;
import com.cdp.codpattern.app.zombies.service.ZombiesStartupDiagnostics;
import com.google.gson.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraftforge.gametest.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import java.nio.file.*;
import java.util.*;

@GameTestHolder("codpattern_npc")
@PrefixGameTestTemplate(false)
public final class ZombiesNpcDraftValidationGameTests {
    private static ZombiesNpcEditorDraft draft(BlockPos pos){var d=new ZombiesNpcEditorDraft(ZombiesNpcConfig.empty());var npc=d.addNpc(new ZombiesNpcConfig.Position(pos.getX(),pos.getY(),pos.getZ(),0));var rule=d.addRule(npc);ZombiesNpcSharedCanvas.ensure(d);return d;}
    @GameTest(template="empty",batch="campaign",timeoutTicks=100)
    public static void missingPersonThenMissingFalsePortHaveNamedRepairableDiagnostics(GameTestHelper h){
        var d=draft(h.absolutePos(new BlockPos(1,2,1)));var npc=d.npcs().get(0).getAsJsonObject();var rule=npc.getAsJsonArray("rules").get(0).getAsJsonObject();var entry=ZombiesNpcGraphDraft.nodes(rule).get(0).getAsJsonObject();String next=entry.get("next").getAsString();var branch=ZombiesNpcGraphDraft.add(rule,ZombiesNpcGraph.Type.BRANCH,180,100,null);entry.addProperty("next",branch.get("id").getAsString());branch.addProperty("next",next);var test=branch.getAsJsonObject("condition").getAsJsonArray("tests").get(0).getAsJsonObject();test.addProperty("kind","NPC_STATE");test.addProperty("item","alive");test.addProperty("reference","");String before=d.snapshot();
        try{ZombiesNpcDraftValidation.parse("第二关",d.options());throw new AssertionError("missing person accepted");}catch(ZombiesNpcDraftValidation.Issue e){h.assertTrue(e.getMessage().contains("检查人物")&&e.getMessage().contains("第二关")&&e.node.equals(branch.get("id").getAsString())&&!e.getMessage().contains("Failed to invoke"),"missing person names map and exact node rather than record constructor");}h.assertTrue(d.snapshot().equals(before),"validation never mutates unsaved draft");
        test.addProperty("reference",npc.get("id").getAsString());try{d.validated();throw new AssertionError("missing false branch accepted");}catch(ZombiesNpcDraftValidation.Issue e){h.assertTrue(e.getMessage().contains("不满足")&&e.getMessage().contains("结束节点"),"next missing field says exactly which output to connect");}
        String end=ZombiesNpcGraphDraft.nodes(rule).asList().stream().map(JsonElement::getAsJsonObject).filter(n->n.get("type").getAsString().equals("END")).findFirst().orElseThrow().get("id").getAsString();branch.addProperty("onFalse",end);h.assertTrue(d.validated().npcs().size()==1,"choosing person and connecting false branch repairs same draft");
        d.setTrigger(npc,rule,"INITIAL");h.assertTrue(d.validated().npcs().get(0).rules().get(0).graph().entry().initialization()!=null,"dialogue chain can continue after entry-side initialization");
                var legacy=draft(h.absolutePos(new BlockPos(2,2,2)));var ln=legacy.npcs().get(0).getAsJsonObject();ln.getAsJsonArray("rules").asList().clear();var lr=legacy.addRule(ln);var la=lr.getAsJsonArray("actions").get(0).getAsJsonObject();ZombiesNpcEditorDraft.setKind(la,ZombiesNpcConfig.Kind.NPC,null);la.remove("text");legacy.setTrigger(ln,lr,"INITIAL");h.assertTrue(legacy.validated().npcs().get(0).rules().get(0).graph()!=null,"valid legacy NPC-only rule becomes an actual initialization graph");
        var reflective=new RuntimeException("Failed to invoke constructor 'internal.FullClass(int, String)'",new java.lang.reflect.InvocationTargetException(new IllegalArgumentException("请先选择检查人物")));h.assertTrue(ZombiesStartupDiagnostics.reason(reflective).equals("请先选择检查人物"),"fallback also removes reflective wrapper details");h.succeed();
    }
    @GameTest(template="empty",batch="campaign",timeoutTicks=100)
    public static void realWorkspaceRejectsMissingPersonWithoutPartialWritesThenSavesRepair(GameTestHelper h)throws Exception{try(var f=new CampaignGameTests.Fixture(h)){
        var def=CampaignStore.GSON.toJsonTree(CampaignStore.definition(f.server)).getAsJsonObject();def.getAsJsonArray("events").asList().clear();CampaignStore.atomic(f.definition,def.toString());f.owner.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(com.cdp.codpattern.app.zombies.bootstrap.ZombiesItemRegister.ZOMBIES_DEPLOY_TOOL.get()));
        var load=CampaignCanvasService.perform(f.owner,"canvas_load","{}");var d=draft(f.a.getMapArea().pos1().offset(2,1,2));var npc=d.npcs().get(0).getAsJsonObject();var rule=npc.getAsJsonArray("rules").get(0).getAsJsonObject();var action=ZombiesNpcGraphDraft.nodes(rule).get(1).getAsJsonObject();var branch=ZombiesNpcGraphDraft.add(rule,ZombiesNpcGraph.Type.BRANCH,100,200,null);var entry=ZombiesNpcGraphDraft.nodes(rule).get(0).getAsJsonObject();entry.addProperty("next",branch.get("id").getAsString());branch.addProperty("next",action.get("id").getAsString());branch.addProperty("onFalse",action.get("next").getAsString());var t=branch.getAsJsonObject("condition").getAsJsonArray("tests").get(0).getAsJsonObject();t.addProperty("kind","NPC_STATE");t.addProperty("item","alive");t.addProperty("reference","");var row=load.getAsJsonObject("maps").getAsJsonObject(f.a.getMapName());row.add("config",d.options());var q=new JsonObject();q.add("config",load.get("config"));q.add("maps",load.get("maps"));q.add("revision",load.get("revision"));String before=Files.readString(f.definition);var failed=CampaignCanvasService.perform(f.owner,"canvas_save",q.toString());h.assertTrue(failed.has("error")&&failed.get("error").getAsString().contains("检查人物")&&!failed.get("error").getAsString().contains("Failed to invoke")&&Files.readString(f.definition).equals(before),"actual save response is specific and no campaign writes occur");
        t.addProperty("reference",npc.get("id").getAsString());var repaired=CampaignCanvasService.perform(f.owner,"canvas_save",q.toString());h.assertTrue(!repaired.has("error"),"same workspace saves after fixing target: "+repaired);
    }h.succeed();}
}
