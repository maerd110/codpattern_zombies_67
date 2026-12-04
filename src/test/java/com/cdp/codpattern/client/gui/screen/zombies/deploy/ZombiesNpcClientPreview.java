package com.cdp.codpattern.client.gui.screen.zombies.deploy;

import com.cdp.codpattern.client.gui.screen.zombies.ZombiesNpcDialogueScreen;

import com.cdp.codpattern.app.zombies.deploy.ZombiesDeployDraft;
import com.cdp.codpattern.app.zombies.deploy.ZombiesDeploySnapshot;
import com.cdp.codpattern.app.zombies.npc.*;
import com.cdp.codpattern.zombiesaddon.ZombiesAddonConstants;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.phasetranscrystal.fpsmatch.common.packet.zombies.OpenZombiesDeployToolScreenS2CPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Test-only client render checks, staged exclusively by -PnpcClientPreview. */
@Mod.EventBusSubscriber(modid = ZombiesAddonConstants.MOD_ID, value = Dist.CLIENT)
public final class ZombiesNpcClientPreview {
    private static boolean changingLanguage;
    private static boolean finished;
    private static int renderCount;
    private static java.util.concurrent.CompletableFuture<Void> languageReload;
    @Mod.EventBusSubscriber(modid = ZombiesAddonConstants.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            if (Boolean.getBoolean("codpattern.npc.clientPreview")) event.enqueueWork(() ->
                    GLFW.glfwHideWindow(Minecraft.getInstance().getWindow().getWindow()));
        }
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) throws Exception {
        if (!Boolean.getBoolean("codpattern.npc.clientPreview") || finished || event.phase != TickEvent.Phase.END) return;
        Minecraft client = Minecraft.getInstance();
        if (languageReload != null && languageReload.isDone()) {
            languageReload.join();
            // Hidden windows need no splash-screen fade-out before off-screen capture.
            client.setOverlay(null);
        }
        if (client.getOverlay() == null && client.screen != null
                && client.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen")) {
            client.setScreen(new TitleScreen());
        }
        if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null) return;
        if (!changingLanguage) {
            changingLanguage = true;
            client.options.languageCode = "zh_cn";
            client.getLanguageManager().setSelected("zh_cn");
            languageReload = client.reloadResourcePacks();
            return;
        }
        finished = true;
        Path output = Path.of(System.getProperty("codpattern.npc.clientPreviewOutput"));
        Files.createDirectories(output);
        try {
            var snapshot = ZombiesNpcRepository.GSON.fromJson("{\"selectedMap\":\"剧情测试关卡\",\"workspaceStage\":\"object_marking\"}", ZombiesDeploySnapshot.class);
            var parent = new ZombiesDeployToolScreen(new OpenZombiesDeployToolScreenS2CPacket(snapshot));
            render(parent, 640, 360, output.resolve("deployment-entry.png"));
            var screen = new ZombiesNpcDeployScreen(parent, new ZombiesDeployDraft("剧情测试关卡", "INITIAL", -1, "MVP1_MINIMAL", java.util.Map.of()));
            var working = new ZombiesNpcEditorDraft(fixture());
            set(screen, "draft", working);
            set(screen, "editable", true); set(screen, "npcIndex", 0); set(screen, "ruleIndex", 0); set(screen, "actionIndex", 0);
            set(screen, "barriers", List.of(1, 3, 5));
            for (int page = 0; page < 3; page++) {
                set(screen, "page", page); set(screen, "scroll", 0);
                render(screen, 640, 360, output.resolve("page-" + page + "-640.png"));
                if (page == 1 && button(screen, "新增触发规则").getY() >= button(screen, "delivery ▾").getY())
                    throw new AssertionError("Add rule must precede rule selection");
                if (page == 2 && (button(screen, "新增执行动作").getY() >= button(screen, "delivery ▾").getY()
                        || button(screen, "delivery ▾").getY() >= button(screen, "1. 玩家交出物品 ▾").getY()))
                    throw new AssertionError("Action page order must be add action, current rule, current action");
                render(screen, 320, 240, output.resolve("page-" + page + "-320.png"));
            }
            set(screen, "page", 0); set(screen, "scroll", 5);
            render(screen, 640, 360, output.resolve("dialogue-640.png"));
            set(screen, "page", 2); set(screen, "actionIndex", 3); set(screen, "scroll", 5);
            render(screen, 640, 360, output.resolve("state-patch-640.png"));
            var choices = new ZombiesNpcChoiceScreen(screen, "动作类型", List.of("给予物品", "交出物品", "打开屏障", "改变 NPC 状态"), "打开屏障", value -> value, ignored -> { });
            render(choices, 320, 240, output.resolve("choices-320.png"));
            var selected = new java.util.concurrent.atomic.AtomicReference<ZombiesNpcStackPickerScreen.Entry>();
            var inventory = new ZombiesNpcStackPickerScreen(screen, "从背包中选择物品", List.of(
                    new ZombiesNpcStackPickerScreen.Entry(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.EMERALD, 3), "minecraft:emerald", "绿宝石", 3),
                    new ZombiesNpcStackPickerScreen.Entry(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 2), "minecraft:diamond", "钻石", 2)), selected::set);
            render(inventory, 320, 240, output.resolve("inventory-320.png"));
            inventory.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.Button)
                    .map(child -> (net.minecraft.client.gui.components.Button) child).filter(button -> button.getMessage().getString().isEmpty()).findFirst().orElseThrow().onPress();
            if (selected.get() == null || selected.get().count() != 3) throw new AssertionError("Inventory icon selection callback");
            var blocks = new ZombiesNpcStackPickerScreen(screen, "选择部署方块", List.of(
                    new ZombiesNpcStackPickerScreen.Entry(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE), "minecraft:stone", "石头", 1),
                    new ZombiesNpcStackPickerScreen.Entry(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_PLANKS), "minecraft:oak_planks", "橡木木板", 1)), selected::set);
            render(blocks, 320, 240, output.resolve("blocks-320.png"));
            set(screen, "page", 0); set(screen, "scroll", 0); screen.init(client, 640, 360);
            var name = screen.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.EditBox)
                    .map(child -> (net.minecraft.client.gui.components.EditBox) child)
                    .filter(box -> box.getMessage().getString().equals("显示名称")).findFirst().orElseThrow();
            name.setValue("新的向导");
            if (!working.validated().npcs().get(0).appearance().name().equals("新的向导")) throw new AssertionError("Text editor is detached from draft");
            for (var edit : java.util.Map.of("聊天名字（留空用显示名称）", "电台向导", "聊天名字颜色（#RRGGBB）", "gold", "对话正文颜色（#RRGGBB）", "#00ffaa").entrySet()) {
                screen.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.EditBox)
                        .map(child -> (net.minecraft.client.gui.components.EditBox) child)
                        .filter(box -> box.getMessage().getString().equals(edit.getKey())).findFirst().orElseThrow().setValue(edit.getValue());
            }
            screen.init(client, 640, 360);
            button(screen, "金色 ▾").onPress();
            var palette = client.screen;
            if (!(palette instanceof ZombiesNpcChoiceScreen)) throw new AssertionError("Color presets open graphical choices");
            render(palette, 320, 240, output.resolve("chat-colors-320.png"));
            palette.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.EditBox)
                    .map(child -> (net.minecraft.client.gui.components.EditBox) child).findFirst().orElseThrow().setValue("aqua");
            button(palette, "青色").onPress();
            var styled = working.validated().npcs().get(0).appearance();
            if (!styled.chatName().equals("电台向导") || !styled.nameColor().equals("aqua") || !styled.textColor().equals("#00ffaa"))
                throw new AssertionError("Chat name, hex color and preset selection persist in draft");
            render(screen, 640, 360, output.resolve("chat-settings-640.png"));
            screen.init(client,640,720);
            var debugLabel=((java.util.List<?>)get(screen,"labels")).stream().filter(label->{try{return get(label,"text").equals("NPC 调试模式（关卡全局）");}catch(Exception e){throw new RuntimeException(e);}}).findFirst().orElseThrow();
            int debugY=(int)get(debugLabel,"y")-6;
            var toggle=screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getY()==debugY).map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow();toggle.onPress();
            if(!working.validated().debug())throw new AssertionError("Debug switch enables map-wide diagnostics");
            screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getY()==debugY).map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow().onPress();
            if(working.validated().debug())throw new AssertionError("Debug switch can return to normal play");
            press(screen, "新增 NPC");
            if (working.npcs().size() != 3) throw new AssertionError("Add NPC button");
            if (working.validated().npcs().get(2).dialogueIntervalSeconds() != 1) throw new AssertionError("New NPC defaults to one second");
            set(screen, "page", 1); screen.init(client, 640, 360); press(screen, "新增触发规则");
            if (working.validated().npcs().get(2).rules().get(0).actionIntervalSeconds() != 1) throw new AssertionError("New rule defaults to one second");
            set(screen, "page", 2); screen.init(client, 640, 360); press(screen, "新增执行动作");
            if (working.validated().npcs().get(2).rules().get(0).actions().size() != 2) throw new AssertionError("Add rule/action buttons");
            var firstAction = working.npcs().get(2).getAsJsonObject().getAsJsonArray("rules").get(0).getAsJsonObject().getAsJsonArray("actions").get(0).getAsJsonObject();
            ZombiesNpcEditorDraft.setKind(firstAction, ZombiesNpcConfig.Kind.SET_BLOCK, new ZombiesNpcConfig.Position(1, 64, 2, 0));
            set(screen, "actionIndex", 0); set(screen, "scroll", 0); screen.init(client, 640, 480);
            press(screen, "新增方块放置位置");
            if (working.validated().npcs().get(2).rules().get(0).actions().get(0).blockPlacements().size() != 2) throw new AssertionError("Multiple block GUI placements");
            render(screen, 640, 480, output.resolve("multi-blocks-640.png"));
            render(screen,1280,1300,output.resolve("all-placements-1280.png"));
            if(screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox b && b.getMessage().getString().equals("方块及状态")).count()!=2)
                throw new AssertionError("All block placements must expose their own fields");
            graphChecks(screen, working, client, output);
            sharedGraphChecks(screen,client,output);
            dialogueChecks(screen,client,output);
            for(int angle:new int[]{0,45,110}){
                Screen boxPreview=new Screen(net.minecraft.network.chat.Component.literal("world box")){
                    @Override public void render(GuiGraphics g,int mx,int my,float partial){
                        var view=new com.mojang.blaze3d.vertex.PoseStack();view.translate(160,120,-2000);view.scale(45,45,45);view.mulPose(com.mojang.math.Axis.XP.rotationDegrees(25));view.mulPose(com.mojang.math.Axis.YP.rotationDegrees(angle));
                        var camera=new net.minecraft.world.phys.Vec3(4,-52,-44);var global=RenderSystem.getModelViewStack();global.pushPose();global.mulPoseMatrix(view.last().pose());RenderSystem.applyModelViewMatrix();var before=new Matrix4f(global.last().pose());var localBefore=new Matrix4f(view.last().pose());
                        try{com.cdp.codpattern.event.client.zombies.ZombiesScenarioSelection.renderSelectionBox(view,camera,new net.minecraft.world.phys.AABB(4,-52,-44,5,-51,-43));
                            if(!global.last().pose().equals(before)||!view.last().pose().equals(localBefore))throw new AssertionError("selection box leaked view matrix");
                        }finally{global.popPose();RenderSystem.applyModelViewMatrix();}
                    }
                };
                render(boxPreview,320,240,output.resolve("world-box-"+angle+".png"));
            }
            for(int posture:new int[]{0,1,2,3,4,5}){
                for(int poseYaw:posture==5?new int[]{145,90,270}:new int[]{145}){
                Screen posePreview=new Screen(net.minecraft.network.chat.Component.literal("NPC posture")){
                    @Override public void render(GuiGraphics g,int mx,int my,float partial){
                        g.fill(0,0,width,height,0xFF606873);g.fill(15,200,width-15,202,0xFFA0A7B0);g.flush();
                        var model=new com.cdp.codpattern.client.zombies.ZombiesNpcPoseModel(client.getEntityModels().bakeLayer(net.minecraft.client.model.geom.ModelLayers.PLAYER));model.young=false;model.applyPose(posture,true);
                        var ps=g.pose();ps.pushPose();ps.translate(160,200,250);ps.scale(95,-95,95);ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(poseYaw));
                        if(posture==2){ps.translate(.9,.26,0);ps.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(90));}
                        else if(posture==4){ps.translate(0,.26,-1);ps.mulPose(com.mojang.math.Axis.XP.rotationDegrees(90));}
                        else if(posture==5)ps.translate(0,-.25,0);
                        else if(posture==3)ps.translate(0,-.625,0);
                        else if(posture==1)ps.translate(0,-.55,0);
                        ps.scale(-1,-1,1);ps.translate(0,-1.501,0);
                        var buffers=client.renderBuffers().bufferSource();model.renderToBuffer(ps,buffers.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(net.minecraft.resources.ResourceLocation.tryParse("minecraft:textures/entity/player/wide/steve.png"))),15728880,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,1,1,1,1);buffers.endBatch();ps.popPose();
                    }
                };render(posePreview,320,240,output.resolve("npc-pose-"+posture+(poseYaw==145?"":"-side-"+poseYaw)+".png"));
                }
            }
            coopChecks(client,output);
            scenarioChecks(screen,client,output);
            playerSkinChecks(screen,client,output);
            cursorChecks(client);
            rulesEditorChecks(screen,client,output);
            raritySyncChecks(client,output);
            campaignScreens(output);
            campaignCanvasScreens(output);
            Files.writeString(output.resolve("result.txt"), "PASS "+renderCount+" client renders and interactions: campaign profile/save/editor/vote, scenario card navigation, isolated detail forms, nested entries, scene selection/capture replies, and NPC graph regression checks\n");
        } catch (Throwable failure) {
            Files.writeString(output.resolve("result.txt"), "FAIL " + failure + "\n");
            throw failure;
        } finally { client.stop(); }
    }

    private static void graphChecks(ZombiesNpcDeployScreen owner, ZombiesNpcEditorDraft working, Minecraft client, Path output) throws Exception {
        owner.graphSelect(0, 0); owner.init(client, 960, 540); press(owner, "逻辑画布");
        if (!(client.screen instanceof ZombiesNpcGraphScreen graph)) throw new AssertionError("NPC tool opens native graph canvas");
        if (owner.graphRule().getAsJsonObject("graph").getAsJsonArray("nodes").size() != 6) throw new AssertionError("Legacy actions migrate into entry, actions and end");
        render(graph, 960, 540, output.resolve("graph-migrated-960.png"));
        press(graph, "新增触发规则");
        render(graph, 960, 540, output.resolve("graph-new-rule-960.png"));
        var rule = owner.graphRule();
        press(graph, "+ 条件分支"); bindLatest(graph,owner); press(graph, "+ 等待时间"); bindLatest(graph,owner);
        graph.children().stream().filter(c -> c instanceof net.minecraft.client.gui.components.EditBox)
                .map(c -> (net.minecraft.client.gui.components.EditBox)c).filter(b -> b.getMessage().getString().equals("等待时间（秒）")).findFirst().orElseThrow().setValue("0.5");
        if (ZombiesNpcGraphDraft.find(rule,"node_5").get("seconds").getAsDouble()!=.5) throw new AssertionError("Wait inspector edits duration");
        press(graph,"删除节点");press(graph,"撤销");
        rule=owner.graphRule();
        if(ZombiesNpcGraphDraft.nodes(rule).size()!=5) throw new AssertionError("Undo restores deleted node");
        // History restores rule objects; read through the owner after undo/redo.
        rule=owner.graphRule();press(graph,"重做");rule=owner.graphRule();
        if(ZombiesNpcGraphDraft.nodes(rule).size()!=4) throw new AssertionError("Redo deletes restored node");
        press(graph,"+ 动作");
        var picker=client.screen;
        picker.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("DIALOGUE");
        button(picker,"● " + net.minecraft.network.chat.Component.translatable("gui.codpattern.zombies.npc.kind.DIALOGUE").getString()).onPress();
        bindLatest(graph,owner);rule=owner.graphRule();
        double baseY=ZombiesNpcGraphDraft.find(rule,"node_1").get("y").getAsDouble();
        String[][] positions={{"node_1","20","160"},{"node_4","230","160"},{"node_2","440","60"},{"node_5","440","280"},{"node_3","650","160"}};
        for(var p:positions){var n=ZombiesNpcGraphDraft.find(rule,p[0]);n.addProperty("x",Double.parseDouble(p[1]));n.addProperty("y",baseY+Double.parseDouble(p[2]));}
        set(graph,"selected","node_2");graph.init(client,960,540);
        graph.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox).map(c->(net.minecraft.client.gui.components.EditBox)c).filter(b->b.getMessage().getString().equals("对话内容")).findFirst().orElseThrow().setValue("准备好，通道即将开启。");
        ZombiesNpcGraphDraft.find(rule,"node_5").getAsJsonObject("action").addProperty("text","请先找来绿宝石。");
        set(graph,"selected","node_4");graph.init(client,960,540);press(graph,"波次达到 ▾");picker=client.screen;
        picker.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("ITEM_ACTOR");
        button(picker,"交互玩家持有物品").onPress();
        render(graph,1280,720,output.resolve("graph-branch-before-wiring.png"));press(graph,"适应画布");
        connect(graph,rule,"node_1","next","node_4");connect(graph,rule,"node_4","next","node_2");connect(graph,rule,"node_4","onFalse","node_5");
        connect(graph,rule,"node_2","next","node_3");connect(graph,rule,"node_5","next","node_3");
        working.validated();
        connect(graph,rule,"node_2","next","node_4");
        if(!ZombiesNpcGraphDraft.find(rule,"node_2").get("next").getAsString().equals("node_3"))throw new AssertionError("Canvas rejects cyclic wire without replacing existing output");
        var entry=ZombiesNpcGraphDraft.find(rule,"node_1");double z=(double)get(graph,"zoom"),px=(double)get(graph,"panX"),py=(double)get(graph,"panY");
        double ex=8+px+(entry.get("x").getAsDouble()+170)*z,ey=94+py+(entry.get("y").getAsDouble()+43)*z;
        graph.mouseClicked(ex,ey,1);
        if(!entry.get("next").getAsString().isEmpty())throw new AssertionError("Right-click disconnects output");
        connect(graph,rule,"node_1","next","node_4");
        var action=ZombiesNpcGraphDraft.find(rule,"node_2");double ax=8+px+(action.get("x").getAsDouble()+50)*z,ay=94+py+(action.get("y").getAsDouble()+10)*z;
        double oldX=action.get("x").getAsDouble();graph.mouseClicked(ax,ay,0);graph.mouseDragged(ax+24,ay+12,0,24,12);graph.mouseReleased(ax+24,ay+12,0);
        if(action.get("x").getAsDouble()<=oldX)throw new AssertionError("Node drag persists canvas coordinates");
        double oldPan=(double)get(graph,"panX");graph.mouseClicked(180,620,2);graph.mouseDragged(200,620,2,20,0);graph.mouseReleased(200,620,2);
        if((double)get(graph,"panX")<=oldPan)throw new AssertionError("Background pan");
        double oldZoom=(double)get(graph,"zoom");graph.mouseScrolled(300,300,1);if((double)get(graph,"zoom")<=oldZoom)throw new AssertionError("Wheel zoom");
        set(graph,"selected","node_2");graph.init(client,960,540);press(graph,"节点属性");
        if(client.screen!=owner)throw new AssertionError("Action property editor opens from node");
        render(owner,640,360,output.resolve("graph-action-properties-640.png"));press(owner,"返回逻辑画布");
        if(client.screen!=graph || !ZombiesNpcGraphDraft.find(owner.graphRule(),"node_2").getAsJsonObject("action").get("text").getAsString().equals("准备好，通道即将开启。"))throw new AssertionError("Node editor returns to same graph and retains inline dialogue");
        set(graph,"selected","node_4");graph.init(client,1280,720);press(graph,"适应画布");
        render(graph,1280,720,output.resolve("graph-final-1280.png"));render(graph,320,240,output.resolve("graph-small-320.png"));
        press(graph,"节点属性");render(graph,320,240,output.resolve("graph-inspector-320.png"));
        set(graph,"overlay",false);set(graph,"selected","node_1");graph.init(client,960,540);press(graph,"节点属性");
        set(owner,"scroll",100);render(owner,640,360,output.resolve("graph-rule-properties-640.png"));
        String currentRule=owner.graphRule().get("id").getAsString();press(owner,"上移");press(owner,"返回逻辑画布");
        if(owner.graphRuleIndex()!=0 || !owner.graphRule().get("id").getAsString().equals(currentRule))throw new AssertionError("Entry properties retain rule-priority ordering");
        working.validated();
    }
    private static void sharedGraphChecks(ZombiesNpcDeployScreen previous,Minecraft client,Path output)throws Exception{
        var owner=new ZombiesNpcDeployScreen((ZombiesDeployToolScreen)get(previous,"parent"),new ZombiesDeployDraft("协同剧情关卡","INITIAL",-1,"MVP1_MINIMAL",java.util.Map.of()));
        var draft=new ZombiesNpcEditorDraft(ZombiesNpcConfig.empty());
        var doctor=draft.addNpc(new ZombiesNpcConfig.Position(1,64,1,0));draft.renameNpc(doctor,"doctor");doctor.getAsJsonObject("appearance").addProperty("name","医生");
        var trade=draft.addRule(doctor);draft.renameRule(doctor,trade,"trade");trade.getAsJsonArray("actions").get(0).getAsJsonObject().addProperty("text","请帮我找到药品。");
        var follow=draft.addRule(doctor);draft.renameRule(doctor,follow,"followup");follow.getAsJsonArray("actions").get(0).getAsJsonObject().addProperty("text","药品收到了，去找守卫吧。");
        var guard=draft.addNpc(new ZombiesNpcConfig.Position(5,64,1,0));draft.renameNpc(guard,"guard");guard.getAsJsonObject("appearance").addProperty("name","守卫");
        var welcome=draft.addRule(guard);draft.renameRule(guard,welcome,"welcome");welcome.addProperty("trigger","AUTO");welcome.getAsJsonArray("actions").get(0).getAsJsonObject().addProperty("text","通道已开启，请继续前进。");
        set(owner,"draft",draft);set(owner,"editable",true);owner.graphSelect(0,0);owner.init(client,1280,720);press(owner,"逻辑画布");
        var graph=(ZombiesNpcGraphScreen)client.screen;graph.init(client,1280,720);press(graph,"适应画布");
        if(((java.util.Map<?,?>)get(graph,"index")).size()!=9)throw new AssertionError("All rules and both NPCs are visible on one canvas");
        crossConnect(graph,trade,"node_1","completed",follow,"node_1");crossConnect(graph,follow,"node_1","completed",welcome,"node_1");
        if(!follow.getAsJsonArray("requires").get(0).getAsString().equals("doctor.trade")||!welcome.getAsJsonArray("requires").get(0).getAsString().equals("doctor.followup"))throw new AssertionError("Cross-rule wires compile into completion dependencies");
        crossConnect(graph,welcome,"node_1","completed",trade,"node_1");
        if(!trade.getAsJsonArray("requires").isEmpty())throw new AssertionError("Cross-rule cycle must not alter prerequisites");
        // Pick the guard node by mouse, despite all flows using the same local node_2 ID.
        var n=ZombiesNpcGraphDraft.find(welcome,"node_2");double z=(double)get(graph,"zoom"),px=(double)get(graph,"panX"),py=(double)get(graph,"panY");
        double x=8+px+(n.get("x").getAsDouble()+50)*z,y=94+py+(n.get("y").getAsDouble()+10)*z;
        graph.mouseClicked(x,y,0);graph.mouseReleased(x,y,0);
        if(!owner.graphNpc().get("id").getAsString().equals("guard"))throw new AssertionError("Selecting another NPC activates its own property context");
        graph.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox).map(c->(net.minecraft.client.gui.components.EditBox)c).filter(b->b.getMessage().getString().equals("对话内容")).findFirst().orElseThrow().setValue("医生让我为你开启通道。");
        if(!ZombiesNpcGraphDraft.find(welcome,"node_2").getAsJsonObject("action").get("text").getAsString().equals("医生让我为你开启通道。")||ZombiesNpcGraphDraft.find(trade,"node_2").getAsJsonObject("action").get("text").getAsString().equals("医生让我为你开启通道。"))throw new AssertionError("Repeated local node IDs do not mix NPC data");
        render(graph,1280,720,output.resolve("shared-canvas-1280.png"));
        var entry=ZombiesNpcSharedCanvas.completion(ZombiesNpcSharedCanvas.find(draft,"doctor.followup"));z=(double)get(graph,"zoom");px=(double)get(graph,"panX");py=(double)get(graph,"panY");
        graph.mouseClicked(8+px+(entry.get("x").getAsDouble()+170)*z,94+py+(entry.get("y").getAsDouble()+43)*z,1);
        if(!welcome.getAsJsonArray("requires").isEmpty())throw new AssertionError("Completion output disconnects outgoing rule dependencies");
        press(graph,"撤销");welcome=ZombiesNpcSharedCanvas.find(draft,"guard.welcome").rule();trade=ZombiesNpcSharedCanvas.find(draft,"doctor.trade").rule();
        if(welcome.getAsJsonArray("requires").size()!=1)throw new AssertionError("Global undo restores another NPC's dependency");
        var f=ZombiesNpcSharedCanvas.find(draft,"doctor.trade");entry=f.entry();z=(double)get(graph,"zoom");px=(double)get(graph,"panX");py=(double)get(graph,"panY");
        double oldX=entry.get("x").getAsDouble(),oldOther=ZombiesNpcGraphDraft.find(welcome,"node_1").get("x").getAsDouble();
        x=8+px+(entry.get("x").getAsDouble()+20)*z;y=94+py+(entry.get("y").getAsDouble()-20)*z;
        graph.mouseClicked(x,y,0);graph.mouseDragged(x+35,y+10,0,35,10);graph.mouseReleased(x+35,y+10,0);
        double moved=f.entry().get("x").getAsDouble()-oldX;
        if(moved<=0 || Math.abs(f.nodes().get(1).get("x").getAsDouble()-250-moved)>.001 || ZombiesNpcGraphDraft.find(welcome,"node_1").get("x").getAsDouble()!=oldOther)throw new AssertionError("Header drag moves exactly one complete rule group");
        press(graph,"撤销");press(graph,"重做");
        f=ZombiesNpcSharedCanvas.find(draft,"doctor.trade");if(f.entry().get("x").getAsDouble()<=oldX)throw new AssertionError("Global redo restores group movement");
        press(graph,"定位当前规则");if(((java.util.Map<?,?>)get(graph,"index")).size()!=9)throw new AssertionError("Focus moves the viewport without hiding other NPCs");
        render(graph,960,540,output.resolve("shared-focused-960.png"));render(graph,320,240,output.resolve("shared-small-320.png"));
        graph.init(client,1280,720);set(graph,"zoom",.2);set(graph,"panX",40.0);set(graph,"panY",0.0);render(graph,1280,720,output.resolve("zoom-20-1280.png"));
        draft.validated();
        graph.init(client,1280,1000);press(graph,"+ 条件分支");bindLatest(graph,owner);
        var r=owner.graphRule();var branch=ZombiesNpcGraphDraft.find(r,"node_4");
        var tests=branch.getAsJsonObject("condition").getAsJsonArray("tests");
        tests.get(0).getAsJsonObject().addProperty("kind","ITEM_ACTOR");tests.get(0).getAsJsonObject().addProperty("negated",true);
        tests.add(ZombiesNpcGraphDraft.test());
        graph.init(client,1280,1000);
        button(graph,"交互玩家未持有物品 ▾");button(graph,"波次达到 ▾");
        press(graph,"新增条件");if(tests.size()!=3)throw new AssertionError("Add condition keeps all existing cards");
        press(graph,"删除条件 2");if(tests.size()!=2)throw new AssertionError("Condition cards delete their own indexed entry");
        press(graph,"交互玩家未持有物品 ▾");var choice=client.screen;
        choice.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("ITEM_ACTOR");
        button(choice,"交互玩家持有物品").onPress();
        if(tests.get(0).getAsJsonObject().get("negated").getAsBoolean())throw new AssertionError("Explicit has-item choice clears missing-item predicate");
        graph.init(client,1280,1000);render(graph,1280,1000,output.resolve("all-conditions-1280.png"));
        ZombiesNpcGraphDraft.connect(r,"node_1","next","node_4");ZombiesNpcGraphDraft.connect(r,"node_4","next","node_2");ZombiesNpcGraphDraft.connect(r,"node_4","onFalse","node_3");draft.validated();
        set(graph,"selected",owner.graphNpc().get("id").getAsString()+"."+r.get("id").getAsString()+"/node_3");graph.init(client,1280,1000);
        press(graph,"结束并标记本规则完成");
        if(ZombiesNpcGraphDraft.find(r,"node_3").get("complete").getAsBoolean())throw new AssertionError("Retry end can be enabled in node inspector");
        press(graph,"只结束本次，下次交互重新判断");draft.validated();
        press(graph,"+ 等待时间");press(graph,"+ 结束");
        if(draft.looseNodes().size()!=2)throw new AssertionError("Palette nodes must remain unassigned until execution wiring");
        graph.init(client,1280,1000);
        var pool=ZombiesNpcSharedCanvas.looseRule(draft);var wait=draft.looseNodes().get(0).getAsJsonObject();var end=draft.looseNodes().get(1).getAsJsonObject();
        wait.addProperty("x",950);wait.addProperty("y",100);end.addProperty("x",950);end.addProperty("y",250);
        graph.init(client,1280,1000);press(graph,"适应画布");
        connect(graph,pool,wait.get("id").getAsString(),"next",end.get("id").getAsString());
        if(draft.looseNodes().size()!=2)throw new AssertionError("Loose-to-loose wiring must not assign the current rule");
        crossConnect(graph,r,"node_4","onFalse",pool,wait.get("id").getAsString());
        if(!draft.looseNodes().isEmpty())throw new AssertionError("Connection to owned node adopts entire loose chain");
        welcome=ZombiesNpcSharedCanvas.find(draft,"guard.welcome").rule();
        int testCount=branch.getAsJsonObject("condition").getAsJsonArray("tests").size();
        crossConnect(graph,welcome,"node_3","completed",r,"node_4");
        if(branch.getAsJsonObject("condition").getAsJsonArray("tests").size()!=testCount+1||!r.getAsJsonArray("requires").isEmpty())throw new AssertionError("End-to-branch wire must add a mid-flow rule check without creating entry prerequisites");
        render(graph,1280,1000,output.resolve("mid-rule-reference-1280.png"));draft.validated();
        connect(graph,r,"node_5","next","node_1");ZombiesNpcGraphDraft.delete(r,"node_6");draft.validated();
        if(!ZombiesNpcGraphDraft.find(r,"node_5").get("next").getAsString().equals("node_1"))throw new AssertionError("Execution wire returns directly to the entry input");
        render(graph,1280,1000,output.resolve("return-wire-1280.png"));
    }
    private static void bindLatest(ZombiesNpcGraphScreen graph,ZombiesNpcDeployScreen owner)throws Exception{
        var pool=owner.graphDraft().looseNodes();if(pool.isEmpty())return;var ref=ZombiesNpcSharedCanvas.adopt(owner.graphDraft(),pool.get(pool.size()-1).getAsJsonObject(),ZombiesNpcSharedCanvas.find(owner.graphDraft(),owner.graphNpc().get("id").getAsString()+"."+owner.graphRule().get("id").getAsString()));
        set(graph,"selected",ref.key());graph.init(Minecraft.getInstance(),960,540);
    }
    private static Object get(Object target,String name)throws Exception{var f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}
    private static void dialogueChecks(ZombiesNpcDeployScreen previous,Minecraft client,Path output)throws Exception{
        var answers=new java.util.ArrayList<ZombiesNpcDialogueNetwork.Answer>();
        for(int i=1;i<=9;i++)answers.add(new ZombiesNpcDialogueNetwork.Answer("a"+i,"选项 "+i+"：我带来你要的物品了。"));
        var view=new ZombiesNpcDialogueNetwork.View(java.util.UUID.randomUUID(),true,-1,net.minecraft.network.chat.Component.literal("北门守卫").withStyle(net.minecraft.ChatFormatting.GOLD),net.minecraft.network.chat.Component.literal("你来得正好。北门封了三天，只有拿到旧路标和书记盖章的人才能出村。\n你愿意帮我找回钥匙吗？"),answers);
        var answer=new java.util.concurrent.atomic.AtomicReference<String>();
        var dialogue=new com.cdp.codpattern.client.gui.screen.zombies.ZombiesNpcDialogueScreen(view,answer::set);
        client.setScreen(dialogue);render(dialogue,640,360,output.resolve("conversation-640.png"));
        render(dialogue,320,240,output.resolve("conversation-320.png"));
        dialogue.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().equals("›")).map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow().onPress();
        var option=dialogue.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getTooltip()!=null).map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow();
        option.onPress();if(!"a4".equals(answer.get()))throw new AssertionError("Small viewport pages answers and sends the selected ID");
        option.onPress();if(!"a4".equals(answer.get()))throw new AssertionError("Double click cannot select again");
        var empty=new com.cdp.codpattern.client.gui.screen.zombies.ZombiesNpcDialogueScreen(new ZombiesNpcDialogueNetwork.View(java.util.UUID.randomUUID(),true,-1,view.name(),view.text(),List.of()),answer::set);
        client.setScreen(empty);render(empty,320,240,output.resolve("conversation-empty-320.png"));empty.onClose();if(!"".equals(answer.get()))throw new AssertionError("Closing sends cancel without choosing an answer");
        var owner=new ZombiesNpcDeployScreen((ZombiesDeployToolScreen)get(previous,"parent"),new ZombiesDeployDraft("选择剧情","INITIAL",-1,"MVP1_MINIMAL",java.util.Map.of()));
        var draft=new ZombiesNpcEditorDraft(ZombiesNpcConfig.empty());var npc=draft.addNpc(new ZombiesNpcConfig.Position(1,64,1,0));var r=draft.addRule(npc);
        set(owner,"draft",draft);set(owner,"editable",true);owner.graphSelect(0,0);owner.init(client,1280,1000);press(owner,"逻辑画布");var graph=(ZombiesNpcGraphScreen)client.screen;
        graph.init(client,1280,1000);press(graph,"+ 等待交互");var click=draft.looseNodes().get(0).getAsJsonObject();press(graph,"+ 玩家选择");var choice=draft.looseNodes().get(1).getAsJsonObject();
        if(!choice.get("type").getAsString().equals("CHOICE")||!click.get("type").getAsString().equals("INTERACT"))throw new AssertionError("New node categories are available in palette");
        choice.addProperty("text","你愿意帮我找到钥匙吗？");choice.addProperty("x",500);choice.addProperty("y",70);click.addProperty("x",280);click.addProperty("y",70);
        set(graph,"selected","_loose/"+choice.get("id").getAsString());graph.init(client,1280,1000);
        press(graph,"新增对话选项");if(choice.getAsJsonArray("options").size()!=2)throw new AssertionError("Option cards expand in place");
        graph.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox b&&b.getMessage().getString().equals("选项 1：按钮文字")).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("我去找钥匙。");
        press(graph,"显示条件：始终显示");var cond=choice.getAsJsonArray("options").get(0).getAsJsonObject().getAsJsonObject("condition");
        cond.getAsJsonArray("tests").get(0).getAsJsonObject().addProperty("value",2);graph.init(client,1280,1000);
        render(graph,1280,1000,output.resolve("choice-inspector-1280.png"));
        graph.init(client,1280,1000);press(graph,"适应画布");var pool=ZombiesNpcSharedCanvas.looseRule(draft);
        crossConnect(graph,pool,click.get("id").getAsString(),"next",pool,choice.get("id").getAsString());
        crossConnect(graph,r,"node_2","next",pool,click.get("id").getAsString());
        if(!draft.looseNodes().isEmpty())throw new AssertionError("Choice and interaction chain adopts rule by wiring");
        graph.init(client,1280,1000);press(graph,"适应画布");
        crossConnect(graph,r,choice.get("id").getAsString(),"option:choice_1",r,"node_3");crossConnect(graph,r,choice.get("id").getAsString(),"option:choice_2",r,"node_1");
        draft.validated();
        if(!ZombiesNpcGraphDraft.target(choice,"option:choice_1").equals("node_3")||!ZombiesNpcGraphDraft.target(choice,"option:choice_2").equals("node_1"))throw new AssertionError("Distinct answer ports wire to independent consequences and entry retry");
        press(graph,"自动整理");set(graph,"selected",owner.graphNpc().get("id").getAsString()+"."+r.get("id").getAsString()+"/"+choice.get("id").getAsString());
        render(graph,1280,720,output.resolve("choice-canvas-1280.png"));
        graph.init(client,320,240);set(graph,"selected",owner.graphNpc().get("id").getAsString()+"."+r.get("id").getAsString()+"/"+choice.get("id").getAsString());press(graph,"节点属性");
        render(graph,320,240,output.resolve("choice-inspector-320.png"));
    }
    private static void coopChecks(Minecraft client,Path output)throws Exception{
        var data=new net.minecraft.nbt.CompoundTag();data.putBoolean("active",true);data.putBoolean("interactive",true);data.putUUID("session",java.util.UUID.randomUUID());data.putLong("bank",3200);data.putDouble("points",1500);data.putString("page","bank");data.putString("task","前往二楼，与焦沃会合并取得钥匙");var choices=new net.minecraft.nbt.ListTag();for(int slot:new int[]{9,10}){var choice=new net.minecraft.nbt.CompoundTag();choice.putInt("slot",slot);var gun=com.tacz.guns.api.item.builder.GunItemBuilder.create().setId(net.minecraft.resources.ResourceLocation.tryParse("tacz:ak47")).setAmmoCount(30).forceBuild();new com.cdp.codpattern.app.zombies.service.ZombiesWeaponItemStackService().writeWeaponTags(gun,new com.cdp.codpattern.app.match.model.RoomId(com.cdp.codpattern.app.match.BuiltInGameModes.ZOMBIES,"preview"),com.cdp.codpattern.app.zombies.model.ZombiesEquipmentSlot.PRIMARY,new com.cdp.codpattern.app.zombies.model.ZombiesWeaponInstanceState("tacz:ak47",slot==9?"epic":"legendary",3,1,slot==9?2:5,1,50,100));choice.put("item",gun.save(new net.minecraft.nbt.CompoundTag()));choices.add(choice);}data.put("guns",choices);var list=new net.minecraft.nbt.ListTag();
        for(int i=0;i<3;i++){var npc=new net.minecraft.nbt.CompoundTag();npc.putInt("id",20+i);npc.putString("name",i==0?"焦沃":"支援队员 "+i);npc.putString("gun",net.minecraft.network.chat.Component.Serializer.toJson(net.minecraft.network.chat.Component.literal("AK-47")));npc.putString("rarity",i==0?"epic":"rare");npc.putInt("level",4);npc.putInt("upgrade",2);npc.putFloat("hp",20);npc.putBoolean("called",i==0);list.add(npc);}data.put("npcs",list);
        com.cdp.codpattern.client.zombies.ZombiesCoopClient.accept(new ZombiesCoopNetwork.State(data));var bank=client.screen;
        // The real TaCZ entry point must be cancelled before it accesses the player or sends any packet.
        // A null player makes an accidentally unapplied mixin fail immediately instead of silently passing.
        var crawl=new com.tacz.guns.client.gameplay.LocalPlayerCrawl(null);
        var flag=crawl.getClass().getDeclaredField("isCrawling");flag.setAccessible(true);
        var cooldown=crawl.getClass().getDeclaredField("crawCooldownTicks");cooldown.setAccessible(true);
        flag.setBoolean(crawl,true);cooldown.setInt(crawl,10);
        for(int repeat=0;repeat<40;repeat++){crawl.crawl(true);if(crawl.isCrawling()||cooldown.getInt(crawl)!=0)throw new AssertionError("Held crawl input must never start a pose or cooldown in zombies");}

        render(bank,320,240,output.resolve("coop-bank-320.png"));var amount=bank.children().stream().filter(w->w instanceof net.minecraft.client.gui.components.EditBox).map(w->(net.minecraft.client.gui.components.EditBox)w).findFirst().orElseThrow();amount.setValue("250");amount.setValue("-1");if(!amount.getValue().equals("250"))throw new AssertionError("bank rejects negative entry");
        var update=data.copy();update.putString("page","");update.putLong("bank",3450);com.cdp.codpattern.client.zombies.ZombiesCoopClient.accept(new ZombiesCoopNetwork.State(update));if(client.screen!=bank||!amount.getValue().equals("250"))throw new AssertionError("live bank update must preserve typed amount and screen");
        render(bank,640,360,output.resolve("coop-bank-640.png"));
        data.putString("page","npc");data.putInt("focus",20);data.putUUID("token",java.util.UUID.randomUUID());com.cdp.codpattern.client.zombies.ZombiesCoopClient.accept(new ZombiesCoopNetwork.State(data));render(client.screen,320,240,output.resolve("coop-npc-320.png"));render(client.screen,640,360,output.resolve("coop-npc-640.png"));
        var manager=client.screen;manager.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().equals("选择背包中的枪械进行交换")).map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow().onPress();render(client.screen,320,240,output.resolve("coop-gun-choice-320.png"));render(client.screen,640,360,output.resolve("coop-gun-choice-640.png"));if(client.screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().isEmpty()).count()!=2)throw new AssertionError("inventory chooser lists server-provided slots without a held gun");client.setScreen(manager);
        data.putString("page","");com.cdp.codpattern.client.zombies.ZombiesCoopClient.accept(new ZombiesCoopNetwork.State(data));Screen hud=new Screen(net.minecraft.network.chat.Component.literal("coop hud")){@Override public void render(GuiGraphics g,int x,int y,float partial){com.cdp.codpattern.client.zombies.ZombiesCoopClient.renderHud(g,width,height);}};
        render(hud,320,240,output.resolve("coop-hud-320.png"));render(hud,640,360,output.resolve("coop-hud-640.png"));
        var wheel=new com.cdp.codpattern.client.gui.screen.zombies.ZombiesCoopWheelScreen(-1);render(wheel,640,360,output.resolve("coop-wheel-640.png"));render(wheel,320,240,output.resolve("coop-wheel-320.png"));for(int i=0;i<6;i++){double angle=-Math.PI/2+i*Math.PI/3;if(wheel.sector(160+Math.cos(angle)*55,120+Math.sin(angle)*55)!=i)throw new AssertionError("Six equal wheel hit sectors");}if(wheel.sector(160,120)!=-1||wheel.sector(0,0)!=-1)throw new AssertionError("Wheel dead zone and outer bounds must cancel");
        // Modal panels close on backdrop click, not on empty space inside the panel.
        client.setScreen(bank);render(bank,640,360,output.resolve("coop-bank-dismiss-640.png"));bank.mouseClicked(131,76,0);if(client.screen!=bank)throw new AssertionError("Inside panel click must not dismiss bank");bank.mouseClicked(1,1,0);if(client.screen==bank)throw new AssertionError("Backdrop click must close bank");
        client.setScreen(manager);manager.init(client,640,360);manager.mouseClicked(1,1,0);if(client.screen==manager)throw new AssertionError("Backdrop click must close NPC management");
        var oldKey=com.cdp.codpattern.client.zombies.ZombiesCoopClient.BANK.getKey();boolean oldMode=com.cdp.codpattern.zombiesaddon.ZombiesClientConfig.holdWheel();
        try{
            com.cdp.codpattern.zombiesaddon.ZombiesClientConfig.setHoldWheel(false);
            com.cdp.codpattern.client.zombies.ZombiesCoopClient.BANK.setKey(com.mojang.blaze3d.platform.InputConstants.Type.MOUSE.getOrCreate(3));
            var toggle=new com.cdp.codpattern.client.gui.screen.zombies.ZombiesCoopWheelScreen(-1);client.setScreen(toggle);toggle.init(client,320,240);toggle.mouseReleased(160,120,3);toggle.mouseClicked(160,120,3);if(client.screen==toggle)throw new AssertionError("Mouse-bound wheel key must toggle the open wheel closed");
            com.cdp.codpattern.client.zombies.ZombiesCoopClient.BANK.setKey(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_K));
            toggle=new com.cdp.codpattern.client.gui.screen.zombies.ZombiesCoopWheelScreen(-1);client.setScreen(toggle);toggle.init(client,320,240);toggle.keyReleased(org.lwjgl.glfw.GLFW.GLFW_KEY_K,0,0);toggle.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_K,0,0);if(client.screen==toggle)throw new AssertionError("Keyboard wheel key must toggle closed");
            com.cdp.codpattern.zombiesaddon.ZombiesClientConfig.setHoldWheel(true);var held=new com.cdp.codpattern.client.gui.screen.zombies.ZombiesCoopWheelScreen(-1);client.setScreen(held);render(held,320,240,output.resolve("coop-wheel-hold-320.png"));held.mouseMoved(208,92);held.keyReleased(org.lwjgl.glfw.GLFW.GLFW_KEY_K,0,0);if(!(client.screen instanceof com.cdp.codpattern.client.gui.screen.zombies.ZombiesNpcCommandScreen))throw new AssertionError("Release held wheel at call opens explicit NPC selection");
            render(client.screen,640,360,output.resolve("coop-npc-selection-640.png"));render(client.screen,320,240,output.resolve("coop-npc-selection-320.png"));if(client.screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().isEmpty()).count()!=2)throw new AssertionError("NPC picker shows two room candidates per small viewport with scrolling");
            var bindings=new net.minecraft.client.gui.screens.controls.KeyBindsScreen(manager,client.options);client.setScreen(bindings);render(bindings,640,360,output.resolve("coop-key-settings-640.png"));var modeButton=bindings.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().startsWith("协作轮盘：")).map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow();modeButton.onPress();if(com.cdp.codpattern.zombiesaddon.ZombiesClientConfig.holdWheel())throw new AssertionError("Vanilla key binding settings persist click/hold preference");if(java.util.Arrays.stream(client.options.keyMappings).noneMatch(k->k==com.cdp.codpattern.client.zombies.ZombiesCoopClient.DROP_GUN))throw new AssertionError("Gun drop binding must be registered in vanilla controls");
        }finally{com.cdp.codpattern.client.zombies.ZombiesCoopClient.BANK.setKey(oldKey);net.minecraft.client.KeyMapping.resetMapping();com.cdp.codpattern.zombiesaddon.ZombiesClientConfig.setHoldWheel(oldMode);}
        data.putString("orderMode","guard");data.putString("orderName","焦沃");com.cdp.codpattern.client.zombies.ZombiesCoopClient.accept(new ZombiesCoopNetwork.State(data));render(hud,640,360,output.resolve("coop-order-target-640.png"));data.remove("orderMode");data.remove("orderName");com.cdp.codpattern.client.zombies.ZombiesCoopClient.accept(new ZombiesCoopNetwork.State(data));
        var namedGun=com.tacz.guns.api.item.builder.GunItemBuilder.create().setId(net.minecraft.resources.ResourceLocation.tryParse("tacz:ak47")).forceBuild();var nativeName=com.cdp.codpattern.client.zombies.ZombiesGunNames.display(namedGun).getString();if(nativeName.equals("item.tacz.modern_kinetic_gun"))throw new AssertionError("Gun name must resolve by gun-pack ID on the client, not the server's generic item key");namedGun.setHoverName(net.minecraft.network.chat.Component.literal("测试用定制步枪"));var serverNpc=new net.minecraft.nbt.CompoundTag();serverNpc.putString("gun","{\"text\":\"item.tacz.modern_kinetic_gun\"}");serverNpc.put("weapon",namedGun.save(new net.minecraft.nbt.CompoundTag()));if(!com.cdp.codpattern.client.zombies.ZombiesCoopClient.gun(serverNpc).getString().equals("测试用定制步枪"))throw new AssertionError("Server-supplied weapon data preserves custom names and overrides generic baked names");
        var marks=new net.minecraft.nbt.ListTag();var ping=new net.minecraft.nbt.CompoundTag();ping.putDouble("z",-6);ping.putString("text","队友 · item.tacz.modern_kinetic_gun");ping.putString("sender","队友");ping.put("weapon",namedGun.save(new net.minecraft.nbt.CompoundTag()));ping.putBoolean("gun",true);ping.putString("rarity","epic");ping.putInt("level",3);ping.putInt("upgrade",5);marks.add(ping);
        var labels=com.cdp.codpattern.client.zombies.ZombiesTeamPingRenderer.project(new Matrix4f(),new Matrix4f().perspective((float)Math.toRadians(70),4f/3,.05f,128),net.minecraft.world.phys.Vec3.ZERO,marks);
        if(labels.size()!=1||labels.get(0).meters()!=6||!labels.get(0).text().equals("队友 · 测试用定制步枪")||labels.get(0).upgrade()!=5)throw new AssertionError("World ping resolves client gun names while preserving sender, distance, and upgrades");
        if(!com.cdp.codpattern.client.zombies.ZombiesTeamPingRenderer.project(new Matrix4f().rotateY((float)Math.PI),new Matrix4f().perspective((float)Math.toRadians(70),4f/3,.05f,128),net.minecraft.world.phys.Vec3.ZERO,marks).isEmpty())throw new AssertionError("Markers behind the camera must not mirror into view");
        Screen throughWall=new Screen(net.minecraft.network.chat.Component.literal("team ping")){@Override public void render(GuiGraphics g,int x,int y,float partial){g.fill(0,0,width,height,0xFF424951);com.cdp.codpattern.client.zombies.ZombiesTeamPingRenderer.render(g,width,height,labels);}};
        render(throughWall,320,240,output.resolve("team-ping-through-wall-320.png"));
        com.cdp.codpattern.client.zombies.ZombiesCoopClient.accept(new ZombiesCoopNetwork.State(new net.minecraft.nbt.CompoundTag()));if(com.cdp.codpattern.client.zombies.ZombiesCoopClient.active())throw new AssertionError("leave room clears coop HUD");if(com.cdp.codpattern.client.zombies.ZombiesCoopClient.noProne())throw new AssertionError("Leaving room without a player must release the client crawl guard");
    }
    private static void scenarioChecks(ZombiesNpcDeployScreen previous,Minecraft client,Path output)throws Exception{
        // A player dialogue node exposes deletion next to each prose line.
        var d=new ZombiesNpcEditorDraft(ZombiesNpcConfig.empty());var npc=d.addNpc(new ZombiesNpcConfig.Position(1,64,1,0));d.addRule(npc);ZombiesNpcSharedCanvas.ensure(d);
        var node=ZombiesNpcGraphDraft.add(ZombiesNpcSharedCanvas.looseRule(d),ZombiesNpcGraph.Type.CHOICE,600,100,null);node.addProperty("text","保留第一句\n删除第二句");
        var owner=new ZombiesNpcDeployScreen((ZombiesDeployToolScreen)get(previous,"parent"),new ZombiesDeployDraft("删除台词","INITIAL",-1,"MVP1_MINIMAL",java.util.Map.of()));set(owner,"draft",d);set(owner,"editable",true);owner.graphSelect(0,0);owner.init(client,1280,1000);press(owner,"逻辑画布");var graph=(ZombiesNpcGraphScreen)client.screen;set(graph,"selected","_loose/"+node.get("id").getAsString());graph.init(client,1280,1000);press(graph,"删除对话行 2");if(!node.get("text").getAsString().equals("保留第一句"))throw new AssertionError("Delete dialogue prose line removes only the selected line");render(graph,1280,1000,output.resolve("delete-dialogue-line-1280.png"));
        graph.init(client,1280,1000);press(graph,"新增前置问答段");graph.init(client,1280,1000);
        if(node.getAsJsonArray("segments").size()!=1)throw new AssertionError("One choice block holds multiple dialogue segments");
        var part=node.getAsJsonArray("segments").get(0).getAsJsonObject();part.addProperty("text","别开枪！先听我说。");part.addProperty("reply","你是谁？");graph.init(client,1280,1000);render(graph,640,480,output.resolve("segmented-dialogue-editor-640.png"));graph.init(client,1280,1000);press(graph,"预览对话窗口（显示全部选项）");
        if(!(client.screen instanceof ZombiesNpcDialogueScreen first)||!((ZombiesNpcDialogueNetwork.View)get(first,"view")).text().getString().equals("别开枪！先听我说。"))throw new AssertionError("Preview starts at the first authored segment");render(client.screen,640,360,output.resolve("segmented-dialogue-preview-640.png"));press(client.screen,"你是谁？");if(!(client.screen instanceof ZombiesNpcDialogueScreen last)||!((ZombiesNpcDialogueNetwork.View)get(last,"view")).text().getString().equals("保留第一句"))throw new AssertionError("Preview response advances inside the same block");client.screen.onClose();
        var wave=com.google.gson.JsonParser.parseString("{\"wave\":1,\"maxAlive\":8,\"mobs\":[{\"entity\":\"minecraft:zombie\",\"count\":3}]}").getAsJsonObject();
        var speaker=new com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.Speaker("guide","电台向导","gold","white",true,false);
        var dialogue=new com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.Dialogue(1,List.of(new com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.Line("guide","准备好，怪物就要来了。",2)));
        var event=new com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.MapEvent("gate","北门变化",true,2,"",List.of(),com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.Weather.RAIN,18000L);
        var config=new com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig(1,List.of(wave),List.of(speaker),List.of(dialogue),List.of(event));
        var screen=new ZombiesScenarioScreen((Screen)get(previous,"parent"),"图形部署测试");var data=ZombiesNpcRepository.GSON.toJsonTree(config).getAsJsonObject();set(screen,"data",data);set(screen,"saved",data.toString());set(screen,"editable",true);set(screen,"ruleIds",List.of("guide.quest"));client.setScreen(screen);
        screen.init(client,640,480);press(screen,"场景容量设置");screen.init(client,640,480);screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox box&&box.getMessage().getString().equals("单个区域方块上限")).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("120000");screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox box&&box.getMessage().getString().equals("单次事件方块上限")).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("240000");render(screen,640,360,output.resolve("scene-capacity-settings-640.png"));render(screen,320,240,output.resolve("scene-capacity-settings-320.png"));var withLimits=ZombiesNpcRepository.GSON.fromJson(data,com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.class);if(withLimits.snapshotLimits().maxRegionBlocks()!=120000||withLimits.snapshotLimits().maxEventBlocks()!=240000)throw new AssertionError("Settings write real map-scoped capacity fields");screen.onClose();if(get(screen,"data")!=data)throw new AssertionError("Returning from capacity settings preserves working data");
        for(int page=0;page<4;page++){
            scenarioRoot(screen,client,page,640,480);render(screen,640,480,output.resolve("scenario-"+page+"-640.png"));render(screen,320,240,output.resolve("scenario-"+page+"-320.png"));
            if(screen.children().stream().anyMatch(c->c instanceof net.minecraft.client.gui.components.EditBox))throw new AssertionError("Overview must display cards without expanding forms");
            scenarioCard(screen,0);if(screen.children().stream().anyMatch(c->c instanceof net.minecraft.client.gui.components.EditBox))throw new AssertionError("Single click only selects a card");
            press(screen,"编辑所选");render(screen,640,600,output.resolve("scenario-detail-"+page+"-640.png"));render(screen,320,240,output.resolve("scenario-detail-"+page+"-320.png"));
        }
        scenarioRoot(screen,client,0,1280,1200);scenarioCard(screen,0);scenarioCard(screen,0); // Double-click opens detail.
        if(screen.children().stream().noneMatch(c->c instanceof net.minecraft.client.gui.components.EditBox))throw new AssertionError("Double click opens card details");
        press(screen,"管理怪物 · 1 种");press(screen,"新增怪物");
        if(data.getAsJsonArray("waves").get(0).getAsJsonObject().getAsJsonArray("mobs").size()!=2)throw new AssertionError("Mob editor adds independent entries");
        screen.onClose();render(screen,640,480,output.resolve("scenario-mob-cards-640.png"));
        scenarioCard(screen,1);press(screen,"编辑所选");screen.init(client,1280,1200);press(screen,"删除此条目");
        if(!(client.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen confirmation))throw new AssertionError("Deletion asks for confirmation");
        confirmation.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0); // Escape cancels; explicitly confirm next via its first button.
        client.setScreen(screen);screen.init(client,1280,1200);press(screen,"删除此条目");
        ((net.minecraft.client.gui.components.Button)client.screen.children().get(0)).onPress();
        if(data.getAsJsonArray("waves").get(0).getAsJsonObject().getAsJsonArray("mobs").size()!=1)throw new AssertionError("Deleting a card removes only the selected mob");
        scenarioRoot(screen,client,1,1280,1200);scenarioCard(screen,0);press(screen,"编辑所选");screen.init(client,1280,1200);
        screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox box&&box.getMessage().getString().equals("显示名字")).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("广播员");
        if(!data.getAsJsonArray("speakers").get(0).getAsJsonObject().get("name").getAsString().equals("广播员"))throw new AssertionError("Card details edit the existing working copy");
        scenarioRoot(screen,client,2,1280,1200);scenarioCard(screen,0);press(screen,"编辑所选");screen.init(client,1280,1200);press(screen,"管理台词 · 1 句");press(screen,"新增台词");screen.init(client,1280,1200);press(screen,"上移台词");
        var lines=data.getAsJsonArray("dialogues").get(0).getAsJsonObject().getAsJsonArray("lines");if(!lines.get(0).getAsJsonObject().get("text").getAsString().equals("新台词"))throw new AssertionError("Dialogue cards preserve editable playback order");
        screen.onClose();render(screen,640,480,output.resolve("scenario-line-cards-640.png"));
        scenarioRoot(screen,client,3,1280,1400);scenarioCard(screen,0);press(screen,"编辑所选");screen.init(client,1280,1400);press(screen,"需要已完成的 NPC 规则：不限 ▾");button(client.screen,"guide.quest").onPress();
        if(!data.getAsJsonArray("events").get(0).getAsJsonObject().get("rule").getAsString().equals("guide.quest"))throw new AssertionError("Event card edits NPC completion requirements");
        screen.init(client,1280,1400);press(screen,"管理区域变化 · 0 处");press(screen,"新增区域变化");
        var region=data.getAsJsonArray("events").get(0).getAsJsonObject().getAsJsonArray("regions").get(0).getAsJsonObject();
        if(!region.get("mode").getAsString().equals("SCENE"))throw new AssertionError("New regions offer prebuilt scene capture");
        screen.init(client,1280,1400);render(screen,640,1000,output.resolve("scenario-scene-detail-640.png"));
        press(screen,"同时保存场景实体：开启");if(region.get("captureEntities").getAsBoolean())throw new AssertionError("Entity capture toggle disables inclusion");screen.init(client,1280,1400);press(screen,"同时保存场景实体：关闭");if(!region.get("captureEntities").getAsBoolean())throw new AssertionError("Entity capture toggle enables inclusion");
        // Simulate the world corner-selection path, without a live client world.
        press(screen,"到地图框选源场景");
        ZombiesScenarioScreen.selectionInput(true,false,false,new net.minecraft.core.BlockPos(4,-52,-40));ZombiesScenarioScreen.selectionInput(false,true,false,new net.minecraft.core.BlockPos(5,-51,-39));
        var box=ZombiesScenarioScreen.selectionBounds();if(box==null||box.getXsize()!=2||box.getYsize()!=2||box.getZsize()!=2||box.minY!=-52||box.minZ!=-40)throw new AssertionError("World selection highlights inclusive source bounds");
        var hudPreview=new Screen(net.minecraft.network.chat.Component.empty()){@Override public void render(GuiGraphics g,int x,int y,float partial){com.cdp.codpattern.event.client.zombies.ZombiesScenarioSelection.renderSelectionOverlay(g,width,height);}};
        render(hudPreview,640,360,output.resolve("scene-selection-hud-640.png"));render(hudPreview,320,240,output.resolve("scene-selection-hud-320.png"));
        ZombiesScenarioScreen.selectionInput(false,true,true,null);screen.init(client,1280,1400);
        var scene=new com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.Scene(2,2,2,List.of("minecraft:stone","minecraft:air"),List.of(0,1,0,1,0,1,0,1));
        var token=java.util.UUID.randomUUID();set(screen,"pending",token);set(screen,"captureTarget",region);
        var reply=new com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioEditorService.Snapshot("图形部署测试","",null,List.of(),List.of(),true,"",scene);
        ZombiesScenarioScreen.accept(new ZombiesNpcDialogueNetwork.EditorReply(token,ZombiesNpcRepository.GSON.toJson(reply)));
        if(get(screen,"data")!=data||!region.has("scene")||region.getAsJsonObject("to").get("x").getAsInt()!=1)throw new AssertionError("Capture reply attaches the scene while preserving unsaved changes and sizes destination");
        screen.init(client,1280,1400);press(screen,"到地图选择放置位置");ZombiesScenarioScreen.selectionInput(false,true,false,new net.minecraft.core.BlockPos(3,-52,-39));
        if(region.getAsJsonObject("to").get("x").getAsInt()!=4||region.getAsJsonObject("to").get("y").getAsInt()!=-51||region.getAsJsonObject("to").get("z").getAsInt()!=-38||ZombiesScenarioScreen.selecting())throw new AssertionError("Target placement preserves captured dimensions and exits selection mode");
        render(screen,640,1000,output.resolve("scenario-captured-scene-640.png"));var captureChoice=ZombiesScenarioScreen.class.getDeclaredMethod("captureEntities",com.google.gson.JsonObject.class);captureChoice.setAccessible(true);region.remove("captureEntities");if((boolean)captureChoice.invoke(null,region))throw new AssertionError("Saved legacy blocks-only scene keeps entity toggle disabled after reloading");

        screen.init(client,1280,1400);press(screen,"变化方式：场景快照 ▾");button(client.screen,"方块填充").onPress();screen.init(client,1280,1400);
        render(screen,640,1000,output.resolve("scenario-fill-detail-640.png"));screen.init(client,1280,1400);press(screen,"选择部署方块");render(client.screen,320,240,output.resolve("scenario-block-picker-320.png"));client.screen.onClose();screen.init(client,1280,1400);
        press(screen,"变化方式：方块填充 ▾");button(client.screen,"场景快照").onPress();
        if(!region.has("scene")||!region.get("mode").getAsString().equals("SCENE"))throw new AssertionError("Fill/scene mode switching preserves the captured template");
        screen.onClose();render(screen,640,480,output.resolve("scenario-region-cards-640.png"));
        var valid=ZombiesNpcRepository.GSON.fromJson(data,com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.class);
        if(valid.events().get(0).regions().get(0).placements().size()!=8||valid.dialogues().get(0).lines().size()!=2)throw new AssertionError("Cards retain scene snapshots and all other pages in one working copy");
        for(int n=2;n<=6;n++){var copy=wave.deepCopy();copy.addProperty("wave",n);copy.addProperty("maxAlive",n*4);data.getAsJsonArray("waves").add(copy);}
        for(int n=2;n<=4;n++){
            var cast=data.getAsJsonArray("speakers").get(0).getAsJsonObject().deepCopy();cast.addProperty("id","speaker_"+n);cast.addProperty("name",n==2?"守卫":n==3?"电台广播":"旁白");data.getAsJsonArray("speakers").add(cast);
            var speech=data.getAsJsonArray("dialogues").get(0).getAsJsonObject().deepCopy();speech.addProperty("wave",n);data.getAsJsonArray("dialogues").add(speech);
            var ev=data.getAsJsonArray("events").get(0).getAsJsonObject().deepCopy();ev.addProperty("id","event_"+n);ev.addProperty("name",n==2?"北门变化":n==3?"夜幕降临":"旧桥重建");ev.addProperty("minWave",n*2);data.getAsJsonArray("events").add(ev);
        }
        for(int page=0;page<4;page++){scenarioRoot(screen,client,page,1280,720);render(screen,1280,720,output.resolve("scenario-card-overview-"+page+"-1280.png"));}
        scenarioRoot(screen,client,4,1280,900);press(screen,"新增任务指引");screen.init(client,1280,900);screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox b&&b.getMessage().getString().equals("更新后的任务文本（留空清除）")).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("抵达二楼，与焦沃会合");render(screen,640,480,output.resolve("objective-editor-640.png"));render(screen,320,240,output.resolve("objective-editor-320.png"));if(!ZombiesNpcRepository.GSON.fromJson(data,com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.class).tasks().get(0).text().equals("抵达二楼，与焦沃会合"))throw new AssertionError("task editor must update saved configuration");
        scenarioRoot(screen,client,5,1280,1400);press(screen,"新增区域道具");screen.init(client,1280,1400);press(screen,"到地图框选触发区域");ZombiesScenarioScreen.selectionInput(true,false,false,new net.minecraft.core.BlockPos(2,63,2));ZombiesScenarioScreen.selectionInput(false,true,false,new net.minecraft.core.BlockPos(6,66,8));var areaBounds=ZombiesScenarioScreen.selectionBounds();if(areaBounds==null||areaBounds.getXsize()!=5||areaBounds.getYsize()!=4||areaBounds.getZsize()!=7)throw new AssertionError("Area reward world selection stores independent 3D corners");ZombiesScenarioScreen.selectionInput(false,true,true,null);screen.init(client,1280,1400);render(screen,640,480,output.resolve("area-reward-detail-640.png"));render(screen,320,240,output.resolve("area-reward-detail-320.png"));screen.init(client,1280,1400);press(screen,"管理奖励道具 · 1 种");press(screen,"新增奖励道具");screen.init(client,1280,1400);screen.onClose();render(screen,640,480,output.resolve("area-reward-item-cards-640.png"));var areaConfig=ZombiesNpcRepository.GSON.fromJson(data,com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.class);if(areaConfig.areaRewards().size()!=1||areaConfig.areaRewards().get(0).items().size()!=2||areaConfig.tasks().size()!=1)throw new AssertionError("Area rewards save together with other scenario tabs");
        set(screen,"selectionRegion",region);set(screen,"suspended",true);if(!ZombiesScenarioScreen.selecting())throw new AssertionError("Selection context remains active until explicitly ended");
        com.cdp.codpattern.event.client.zombies.ZombiesScenarioSelection.loggedOut(null);if(ZombiesScenarioScreen.selecting())throw new AssertionError("Disconnect clears world selection before another server is joined");
        ZombiesScenarioScreen.disconnected();
    }
    private static void rulesEditorChecks(Screen parent,Minecraft client,Path output)throws Exception{
        var screen=new ZombiesRulesScreen(parent,"武器池测试");set(screen,"kind","wall");var data=com.cdp.codpattern.app.zombies.deploy.ZombiesRulesEditorService.defaults("wall");set(screen,"data",data);set(screen,"saved",data.toString());set(screen,"editable",true);set(screen,"guns",List.of("tacz:ak47","tacz:glock_17","tacz:m4a1","anvil:test"));render(screen,640,480,output.resolve("pool-rarities-640.png"));render(screen,320,240,output.resolve("pool-rarities-320.png"));screen.init(client,1280,1200);
        screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().isEmpty()).map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow().onPress();screen.init(client,1280,1200);screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox b&&b.getMessage().getString().equals("初始权重")).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("80");render(screen,640,480,output.resolve("pool-rarity-params-640.png"));screen.init(client,1280,1200);press(screen,"编辑此品阶枪械 · 1 把");screen.init(client,1280,1200);press(screen,"从所有枪包添加枪械");render(client.screen,640,360,output.resolve("pool-gun-picker-640.png"));render(client.screen,320,240,output.resolve("pool-gun-picker-320.png"));
        var picker=client.screen;picker.init(client,640,480);press(picker,"枪包：全部枪包 · 4 把");client.screen.init(client,640,480);press(client.screen,"anvil [anvil] · 1 把");if(((java.util.List<?>)get(picker,"tiles")).size()!=1)throw new AssertionError("Gun-pack filtering isolates the selected namespace");render(picker,320,240,output.resolve("pool-pack-filter-320.png"));picker.init(client,640,480);press(picker,"枪包：anvil [anvil] · 1 把");client.screen.init(client,640,480);press(client.screen,"全部枪包 · 4 把");

        client.screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().isEmpty()).map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow().onPress();screen.init(client,1280,1200);screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox b&&b.getMessage().getString().equals("枪械权重（0 不出现）")).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("25");var converted=ZombiesRulesScreen.numbers(data);com.cdp.codpattern.app.zombies.deploy.ZombiesRulesEditorService.validate("wall",converted,java.util.Set.of("tacz:ak47","tacz:glock_17","tacz:m4a1"));if(converted.getAsJsonArray("rarityPools").get(0).getAsJsonObject().getAsJsonArray("guns").size()!=2)throw new AssertionError("Picker adds guns to chosen rarity and numeric text serializes as numbers");screen.onClose();render(screen,640,480,output.resolve("pool-gun-cards-640.png"));
        var barriers=com.cdp.codpattern.app.zombies.deploy.ZombiesRulesEditorService.defaults("barriers");set(screen,"kind","barriers");set(screen,"page","root");set(screen,"scroll",0);set(screen,"data",barriers);set(screen,"saved",barriers.toString());screen.init(client,1280,1400);if(screen.children().stream().anyMatch(c->c instanceof net.minecraft.client.gui.components.Button button&&button.getMessage().getString().contains("新增屏障")))throw new AssertionError("No free-standing barrier creation");set(screen,"barriers",List.of(new com.cdp.codpattern.app.zombies.deploy.ZombiesRulesEditorService.BarrierBinding("door","已框选的大门",10,3)));screen.init(client,1280,1400);screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b1&&b1.getMessage().getString().isEmpty()).map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow().onPress();screen.init(client,1280,1400);screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox b1&&b1.getMessage().getString().equals("点数价格")).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("750");render(screen,640,480,output.resolve("barrier-entry-editor-640.png"));render(screen,320,240,output.resolve("barrier-entry-editor-320.png"));com.cdp.codpattern.app.zombies.deploy.ZombiesRulesEditorService.validate("barriers",ZombiesRulesScreen.numbers(barriers),java.util.Set.of());if(!barriers.getAsJsonObject("groups").getAsJsonObject("10").getAsJsonObject("entries").has("3"))throw new AssertionError("Barrier editor edits the selected deployed binding");
        screen.init(client,1280,1400);press(screen,"编辑开门后刷怪／玩家出生组变化");render(screen,320,240,output.resolve("barrier-group-actions-320.png"));
        var rules=com.cdp.codpattern.app.zombies.deploy.ZombiesRulesEditorService.defaults("rules");var custom=com.google.gson.JsonParser.parseString("{\"id\":\"custom_2\",\"damageMultiplier\":1,\"color\":\"#E71DA4\"}").getAsJsonObject();rules.getAsJsonArray("rarities").add(custom);set(screen,"kind","rules");set(screen,"data",rules);set(screen,"pool",custom);set(screen,"page","pool");set(screen,"scroll",0);screen.init(client,640,360);screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox box&&box.getMessage().getString().equals("显示名称（支持中文）")).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow().setValue("终极");if(!custom.get("id").getAsString().equals("custom_2")||!custom.get("displayName").getAsString().equals("终极"))throw new AssertionError("Editing display name must preserve pool binding ID");var nameMethod=ZombiesRulesScreen.class.getDeclaredMethod("rarityName",String.class);nameMethod.setAccessible(true);if(!nameMethod.invoke(screen,"custom_2").equals("终极"))throw new AssertionError("Draft tier cards resolve Chinese display names");render(screen,640,360,output.resolve("custom-rarity-640.png"));render(screen,320,240,output.resolve("rarity-display-name-320.png"));screen.init(client,640,360);screen.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.Button b1&&b1.getMessage().getString().isEmpty()).map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow().onPress();render(client.screen,320,240,output.resolve("rarity-color-320.png"));render(client.screen,640,360,output.resolve("rarity-color-640.png"));var colorScreen=client.screen;var hex=(net.minecraft.client.gui.components.EditBox)get(colorScreen,"hex");hex.setValue("bad");if(button(colorScreen,"使用此颜色").active)throw new AssertionError("Invalid RGB cannot be applied");hex.setValue("#E71DA4");press(colorScreen,"使用此颜色");if(!custom.get("color").getAsString().equals("#E71DA4"))throw new AssertionError("Color selection updates rarity draft");

    }
    private static void raritySyncChecks(Minecraft client,Path output)throws Exception{
        var rules=com.cdp.codpattern.app.zombies.npc.ZombiesNpcRepository.GSON.fromJson("{\"rarities\":[{\"id\":\"custom_2\",\"displayName\":\"终极\",\"color\":\"#E71DA4\",\"damageMultiplier\":1}]}",com.cdp.codpattern.config.zombies.ZombiesWeaponRulesConfig.class);
        var data=new net.minecraft.nbt.CompoundTag();data.put("rarities",ZombiesCoopRuntime.raritySnapshot(rules));com.cdp.codpattern.client.zombies.ZombiesCoopClient.accept(new ZombiesCoopNetwork.State(data));
        if(!com.cdp.codpattern.client.zombies.ZombiesRarityDisplay.fromRarityId("custom_2").orElseThrow().label().equals("终极")||com.cdp.codpattern.client.zombies.ZombiesRarityDisplay.fromRarityId("custom_2").orElseThrow().color()!=0xFFE71DA4)throw new AssertionError("Received room definitions drive client RGB");
        var beam=Class.forName("com.cdp.codpattern.event.client.zombies.ZombiesMysteryBoxBeam").getDeclaredMethod("color",String.class,String.class);beam.setAccessible(true);if(!beam.invoke(null,"CLAIMABLE","custom_2").equals(0xFFE71DA4))throw new AssertionError("Claimable custom-tier beam uses the synchronized color");
        var payload=new net.minecraft.nbt.CompoundTag();payload.putString("gunId","tacz:ak47");payload.putString("rarityId","custom_2");var wall=Class.forName("com.cdp.codpattern.event.client.zombies.ZombiesObjectLabelWorldRenderer").getDeclaredMethod("weaponWallLabel",net.minecraft.nbt.CompoundTag.class);wall.setAccessible(true);var label=wall.invoke(null,payload);if(!get(label,"title").toString().startsWith("终极 ")||!get(label,"titleColor").equals(0xFFE71DA4))throw new AssertionError("Wall-gun title uses synchronized color");
        var gradient=com.cdp.codpattern.client.gui.overlay.zombies.ZombiesHudOverlay.class.getDeclaredMethod("drawHorizontalRarityGradient",GuiGraphics.class,int.class);gradient.setAccessible(true);var hud=new Screen(net.minecraft.network.chat.Component.literal("custom weapon HUD")){
            @Override public void render(GuiGraphics g,int x,int y,float tick){g.fill(0,0,width,height,0xFF101923);int color=com.cdp.codpattern.client.zombies.ZombiesRarityDisplay.fromRarityId("custom_2").orElseThrow().color();g.pose().pushPose();g.pose().translate(width-200,height-70,0);try{gradient.invoke(null,g,color);}catch(Exception ex){throw new RuntimeException(ex);}finally{g.pose().popPose();}g.drawString(client.font,com.cdp.codpattern.client.zombies.ZombiesRarityDisplay.fromRarityId("custom_2").orElseThrow().label()+" · AK-47 · +2",width-195,height-57,color,false);}
        };render(hud,320,240,output.resolve("custom-weapon-hud-320.png"));

        var npc=new net.minecraft.nbt.CompoundTag();npc.putString("rarity","custom_2");if(!com.cdp.codpattern.client.zombies.ZombiesCoopClient.quality(npc).startsWith("终极"))throw new AssertionError("NPC quality uses synchronized Chinese display name");
        var legacy=com.cdp.codpattern.app.zombies.npc.ZombiesCoopRuntime.raritySnapshot(com.cdp.codpattern.config.zombies.ZombiesWeaponRulesConfig.defaults());for(var value:legacy)((net.minecraft.nbt.CompoundTag)value).remove("displayName");com.cdp.codpattern.client.zombies.ZombiesRarityDisplay.receive(legacy);if(!com.cdp.codpattern.client.zombies.ZombiesRarityDisplay.fromRarityId("rare").orElseThrow().label().equals("稀有"))throw new AssertionError("Legacy packets retain original built-in names");
        var other=new net.minecraft.nbt.CompoundTag();other.put("rarities",new net.minecraft.nbt.ListTag());com.cdp.codpattern.client.zombies.ZombiesCoopClient.accept(new ZombiesCoopNetwork.State(other));if(com.cdp.codpattern.client.zombies.ZombiesRarityDisplay.fromRarityId("custom_2").isPresent())throw new AssertionError("Changing rooms replaces rather than merges custom tiers");com.cdp.codpattern.client.zombies.ZombiesCoopClient.clear();
    }
    private static void cursorChecks(Minecraft client)throws Exception{
        var parent=client.screen;var mouse=client.mouseHandler;var window=client.getWindow();boolean active=client.isWindowActive(),grabbed=mouse.isMouseGrabbed();double oldX=mouse.xpos(),oldY=mouse.ypos();double[] nativeX={0},nativeY={0};GLFW.glfwGetCursorPos(window.getWindow(),nativeX,nativeY);
        double x=window.getScreenWidth()*.23,y=window.getScreenHeight()*.82;
        // The preview window is hidden and unfocused, so GLFW deliberately refuses physical cursor warps.
        // Record the platform request while exercising Minecraft's actual screen and mouse-release paths.
        var mover=com.cdp.codpattern.event.client.zombies.ZombiesScreenCursor.class.getDeclaredField("moveCursor");mover.setAccessible(true);var oldMover=mover.get(null);double[] actualX={Double.NaN},actualY={Double.NaN};var moves=new java.util.concurrent.atomic.AtomicInteger();mover.set(null,(java.util.function.BiConsumer<Double,Double>)(px,py)->{actualX[0]=px;actualY[0]=py;moves.incrementAndGet();});
        try{
            client.setWindowActive(true);var first=new Screen(net.minecraft.network.chat.Component.literal("cursor before gameplay")){};client.setScreen(first);set(mouse,"xpos",x);set(mouse,"ypos",y);
            // Save the real closing event, then emulate vanilla's gameplay capture without loading a world.
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new net.minecraftforge.client.event.ScreenEvent.Closing(first));client.screen=null;set(mouse,"xpos",window.getScreenWidth()/2.0);set(mouse,"ypos",window.getScreenHeight()/2.0);set(mouse,"mouseGrabbed",true);
            client.setScreen(new Screen(net.minecraft.network.chat.Component.literal("unrelated GUI")){});
            if(moves.get()==0||Math.abs(actualX[0]-x)>1||Math.abs(actualY[0]-y)>1)throw new AssertionError("Opening any GUI after gameplay must restore its cursor instead of centering: "+actualX[0]+","+actualY[0]);
            var cancelled=new java.util.concurrent.atomic.AtomicInteger();var view=new ZombiesNpcDialogueNetwork.View(java.util.UUID.randomUUID(),true,-1,net.minecraft.network.chat.Component.literal("NPC"),net.minecraft.network.chat.Component.literal("第一段"),List.of(new ZombiesNpcDialogueNetwork.Answer("next","继续说。")));
            client.setScreen(new ZombiesNpcDialogueScreen(view,ignored->cancelled.incrementAndGet()));set(mouse,"xpos",x);set(mouse,"ypos",y);
            var next=new ZombiesNpcDialogueNetwork.View(java.util.UUID.randomUUID(),true,-1,view.name(),net.minecraft.network.chat.Component.literal("第二段"),view.options());ZombiesNpcDialogueScreen.handle(next);
            if(cancelled.get()!=0||Math.abs(actualX[0]-x)>1||Math.abs(actualY[0]-y)>1)throw new AssertionError("Replacing a dialogue page must keep the cursor and must not submit a spurious close request");
            ZombiesNpcDialogueScreen.handle(new ZombiesNpcDialogueNetwork.View(next.token(),false,-1,next.name(),next.text(),List.of()));
            int before=moves.get();client.setWindowActive(false);client.setScreen(new Screen(net.minecraft.network.chat.Component.literal("background GUI")){});if(moves.get()!=before)throw new AssertionError("Background GUI opens must not move the desktop cursor");
        }finally{if(client.screen instanceof ZombiesNpcDialogueScreen screen)set(screen,"submitted",true);client.setWindowActive(active);client.setScreen(parent);mover.set(null,oldMover);GLFW.glfwSetCursorPos(window.getWindow(),nativeX[0],nativeY[0]);set(mouse,"xpos",oldX);set(mouse,"ypos",oldY);set(mouse,"mouseGrabbed",grabbed);}
    }
    private static void playerSkinChecks(Screen parent,Minecraft client,Path output)throws Exception{
        if(!com.cdp.codpattern.client.zombies.ZombiesNpcSkins.lookup("not a player name").isCompletedExceptionally())throw new AssertionError("Invalid profile queries fail before network access");
        String texture=java.util.Base64.getEncoder().encodeToString(("{\"textures\":{\"SKIN\":{\"url\":\"https://textures.minecraft.net/texture/"+"b".repeat(64)+"\"}}}").getBytes(java.nio.charset.StandardCharsets.UTF_8));var profile=new com.cdp.codpattern.app.zombies.npc.ZombiesNpcPlayerSkin("Alex",java.util.UUID.randomUUID().toString(),texture,"");
        var cacheField=com.cdp.codpattern.client.zombies.ZombiesNpcSkins.class.getDeclaredField("TEXTURES");cacheField.setAccessible(true);@SuppressWarnings("unchecked") var cache=(java.util.Map<String,com.cdp.codpattern.client.zombies.ZombiesNpcSkins.Resolved>)cacheField.get(null);cache.put(profile.synced(),new com.cdp.codpattern.client.zombies.ZombiesNpcSkins.Resolved(net.minecraft.resources.ResourceLocation.tryParse("minecraft:textures/entity/player/wide/steve.png"),true));
        var selected=new java.util.concurrent.atomic.AtomicReference<com.cdp.codpattern.app.zombies.npc.ZombiesNpcPlayerSkin>();var screen=new ZombiesNpcSkinScreen(parent,selected::set);screen.init(client,640,360);set(screen,"result",profile);screen.init(client,640,360);render(screen,640,360,output.resolve("player-skin-query-640.png"));render(screen,320,240,output.resolve("player-skin-query-320.png"));screen.init(client,640,360);press(screen,"使用此玩家皮肤");if(selected.get()!=profile||!com.cdp.codpattern.client.zombies.ZombiesNpcSkins.resolve(profile.synced()).slim())throw new AssertionError("Choosing a profile uses the saved snapshot and its slim model cache");cache.remove(profile.synced());
    }
    private static void scenarioRoot(ZombiesScenarioScreen screen,Minecraft client,int page,int width,int height)throws Exception{
        set(screen,"page",page);((java.util.Deque<?>)get(screen,"navigation")).clear();screen.init(client,width,height);
    }
    private static void scenarioCard(ZombiesScenarioScreen screen,int index){
        var cards=screen.children().stream().filter(c->c.getClass().getSimpleName().equals("CardButton")).map(c->(net.minecraft.client.gui.components.Button)c).toList();cards.get(index).onPress();
    }
    private static void connect(ZombiesNpcGraphScreen graph,com.google.gson.JsonObject rule,String from,String port,String to)throws Exception{
        crossConnect(graph,rule,from,port,rule,to);
    }
    private static void crossConnect(ZombiesNpcGraphScreen graph,com.google.gson.JsonObject fromRule,String from,String port,com.google.gson.JsonObject toRule,String to)throws Exception{
        var a=ZombiesNpcGraphDraft.find(fromRule,from);var b=ZombiesNpcGraphDraft.find(toRule,to);
        if(port.equals("completed"))a=ZombiesNpcGraphDraft.nodes(fromRule).asList().stream().map(com.google.gson.JsonElement::getAsJsonObject).filter(n->n.get("type").getAsString().equals("END")&&(!n.has("complete")||n.get("complete").getAsBoolean())).findFirst().orElseThrow();
        double z=(double)get(graph,"zoom"),px=(double)get(graph,"panX"),py=(double)get(graph,"panY");
        double ax=8+px+(a.get("x").getAsDouble()+170)*z,ay=94+py+(a.get("y").getAsDouble()+(port.startsWith("option:")?43+ZombiesNpcGraphDraft.ports(a).indexOf(port)*22:port.equals("onFalse")?68:43))*z;
        double bx=8+px+b.get("x").getAsDouble()*z,by=94+py+(b.get("y").getAsDouble()+(port.equals("completed")&&java.util.Set.of("ENTRY","BRANCH","AWAIT").contains(b.get("type").getAsString())?68:43))*z;
        graph.mouseClicked(ax,ay,0);graph.mouseReleased(ax,ay,0);graph.mouseClicked(bx,by,0);graph.mouseReleased(bx,by,0);
    }

    private static ZombiesNpcConfig fixture() {
        var position = new ZombiesNpcConfig.Position(10.5, 64, 20.5, 90);
        var take = new ZombiesNpcConfig.Action(ZombiesNpcConfig.Kind.TAKE_ITEM, null, null, null, "minecraft:emerald", 3, null, null, 0);
        var give = new ZombiesNpcConfig.Action(ZombiesNpcConfig.Kind.GIVE_ITEM, null, null, null, "minecraft:diamond", 2, null, null, 0);
        var open = new ZombiesNpcConfig.Action(ZombiesNpcConfig.Kind.OPEN_BARRIER, null, null, null, null, 0, null, null, 3);
        var change = new ZombiesNpcConfig.Action(ZombiesNpcConfig.Kind.NPC, null,
                new ZombiesNpcConfig.Appearance(null, null, ZombiesNpcConfig.Pose.SITTING, false, position), null, null, 0, null, null, 0, "通道已开启，去出口见我。");
        var rule = new ZombiesNpcConfig.Rule("delivery", ZombiesNpcConfig.Trigger.INTERACT, 14, List.of(3), true, List.of(), List.of(take, give, open, change), 0, "", 1);
        var guide = new ZombiesNpcConfig.Npc("guide", new ZombiesNpcConfig.Appearance("向导", "minecraft:textures/entity/player/wide/steve.png", ZombiesNpcConfig.Pose.SITTING, true, position), "请替我找来三颗绿宝石。\n找到后可以打开通道。", List.of(rule));
        var guard = new ZombiesNpcConfig.Npc("guard", new ZombiesNpcConfig.Appearance("守卫", null, ZombiesNpcConfig.Pose.STANDING, true, position), "保持警惕。", List.of());
        return new ZombiesNpcConfig(1, List.of(guide, guard));
    }
    private static void set(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name); field.setAccessible(true); field.set(target, value);
    }
    private static void campaignScreens(Path output)throws Exception{
        var d=com.google.gson.JsonParser.parseString("{\"campaigns\":[{\"id\":\"story\",\"name\":\"失落之城\",\"chapters\":[{\"id\":\"school\",\"name\":\"品学楼\",\"map\":\"学校\"}]}],\"itemNames\":[{\"id\":\"letter\",\"name\":\"盖章通行证\"}],\"collectionNames\":[{\"id\":\"medal\",\"name\":\"品学楼通关纪念\"}],\"saves\":[{\"id\":\"s1\",\"name\":\"失落之城 · 老人获救路线\",\"point\":{\"chapter\":\"school\",\"checkpoint\":\"安全屋\"}}],\"people\":[{\"id\":\"p1\",\"name\":\"MIRinn\"}],\"public\":true}").getAsJsonObject();
        var screen=new CampaignScreen(null,false);set(screen,"data",d);render(screen,640,360,output.resolve("campaign-home-640.png"));render(screen,320,240,output.resolve("campaign-home-320.png"));
        press(screen,"管理 / 删除我的存档");render(screen,640,360,output.resolve("campaign-save-manager-640.png"));render(screen,320,240,output.resolve("campaign-save-manager-320.png"));press(screen,"删除：失落之城 · 老人获救路线");if(!(Minecraft.getInstance().screen instanceof net.minecraft.client.gui.screens.ConfirmScreen))throw new AssertionError("Deleting must require explicit confirmation");Minecraft.getInstance().screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE,0,0);
        var detail=d.deepCopy();detail.add("save",com.cdp.codpattern.app.zombies.campaign.CampaignRuntime.freshSave("story","school"));detail.addProperty("revision","fixture");set(screen,"data",detail);set(screen,"view","save");render(screen,320,240,output.resolve("campaign-save-detail-delete-320.png"));button(screen,"删除这份存档");
        if(screen.children().stream().anyMatch(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().equals("失落之城")))throw new AssertionError("Personal homepage must not contain campaign launch catalog");
        var deletion=com.google.gson.JsonParser.parseString("{\"version\":1,\"campaigns\":[{\"id\":\"junk\",\"name\":\"新战役\",\"chapters\":[{\"id\":\"a\",\"name\":\"首关\",\"map\":\"school\"}]},{\"id\":\"keep\",\"name\":\"保留\",\"chapters\":[{\"id\":\"b\",\"name\":\"另一关\",\"map\":\"city\"}]}],\"events\":[{\"id\":\"ev\",\"name\":\"本关事件\",\"chapter\":\"a\",\"effects\":[]}],\"canvas\":{\"links\":[],\"tags\":[],\"references\":[],\"resources\":[{\"id\":\"r\",\"resource\":\"event:ev\"}],\"layout\":{}}}").getAsJsonObject();CampaignCanvasScreen.deleteCampaignDraft(deletion,"junk");var valid=com.cdp.codpattern.app.zombies.campaign.CampaignStore.GSON.fromJson(deletion,com.cdp.codpattern.app.zombies.campaign.CampaignDefinition.class);if(valid.campaigns().size()!=1||!valid.campaigns().get(0).id().equals("keep")||!valid.events().isEmpty()||!valid.canvas().resources().isEmpty())throw new AssertionError("Campaign deletion must preserve other campaign and remove owned event references");
        var noSaves=d.deepCopy();noSaves.add("saves",new com.google.gson.JsonArray());set(screen,"data",noSaves);set(screen,"view","home");render(screen,640,360,output.resolve("campaign-home-no-saves-640.png"));press(screen,"管理 / 删除我的存档");render(screen,320,240,output.resolve("campaign-empty-save-manager-320.png"));if(screen.children().stream().anyMatch(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().startsWith("删除：")))throw new AssertionError("Campaign definitions must never be offered as personal saves to delete");
        var lobby=com.google.gson.JsonParser.parseString("{\"instance\":\"lobby1\",\"map\":\"学校\",\"host\":true,\"hostId\":\"00000000-0000-0000-0000-000000000001\",\"campaigns\":[\"story\"],\"members\":[{\"id\":\"00000000-0000-0000-0000-000000000001\",\"name\":\"房主\",\"host\":true},{\"id\":\"00000000-0000-0000-0000-000000000002\",\"name\":\"队员\",\"host\":false}]}").getAsJsonObject();com.cdp.codpattern.client.zombies.CampaignClient.lobby=lobby;set(screen,"data",d);set(screen,"view","lobby");render(screen,640,360,output.resolve("campaign-room-host-640.png"));render(screen,320,240,output.resolve("campaign-room-host-320.png"));set(screen,"scroll",0);screen.init(Minecraft.getInstance(),320,240);if(screen.children().stream().noneMatch(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().equals("转让房主")))throw new AssertionError("Host transfer button visible without personal-home navigation");lobby.addProperty("host",false);render(screen,320,240,output.resolve("campaign-room-guest-320.png"));com.cdp.codpattern.client.zombies.CampaignClient.lobby=new com.google.gson.JsonObject();
        String oldRoom=new com.cdp.codpattern.app.match.model.RoomId("zombies","旧城").encode(),newRoom=new com.cdp.codpattern.app.match.model.RoomId("zombies","学校").encode();com.cdp.codpattern.client.ClientMatchState.setRoomContext(oldRoom);var state=new com.google.gson.JsonObject();state.addProperty("view","poll");var room=new com.google.gson.JsonObject();room.addProperty("instance","round2");room.addProperty("roomKey",newRoom);state.add("room",room);com.cdp.codpattern.client.zombies.CampaignClient.updateRoomData(state);if(!newRoom.equals(com.cdp.codpattern.client.ClientMatchState.roomContextName())||!newRoom.equals(com.cdp.codpattern.client.zombies.ClientZombiesState.currentRoomKey()))throw new AssertionError("Chapter transfer updates shared room context used by label and weapon HUD, not just campaign UI");com.cdp.codpattern.client.zombies.CampaignClient.updateRoomData(new com.google.gson.JsonObject());if(!newRoom.equals(com.cdp.codpattern.client.zombies.ClientZombiesState.currentRoomKey()))throw new AssertionError("Viewing profile does not clear active room context");state.remove("room");com.cdp.codpattern.client.zombies.CampaignClient.updateRoomData(state);
        delayedCampaignVoteReply(output);
        if(com.cdp.codpattern.client.gui.overlay.zombies.ZombiesHudOverlay.resultCycleComplete(9999)||!com.cdp.codpattern.client.gui.overlay.zombies.ZombiesHudOverlay.resultCycleComplete(10000)||!com.cdp.codpattern.client.gui.overlay.zombies.ZombiesHudOverlay.resultCycleComplete(60000))throw new AssertionError("Settlement runs one complete two-page cycle, never loops indefinitely");
        var config=com.cdp.codpattern.app.zombies.campaign.CampaignStore.GSON.toJsonTree(com.cdp.codpattern.app.zombies.campaign.CampaignDefinition.empty()).getAsJsonObject();var editor=new CampaignScreen(null,true);set(editor,"config",config);set(editor,"view","editor");set(editor,"data",new com.google.gson.JsonObject());render(editor,640,360,output.resolve("campaign-editor-640.png"));render(editor,320,240,output.resolve("campaign-editor-320.png"));
        press(editor,"战役");render(editor,320,240,output.resolve("campaign-catalog-320.png"));press(editor,"＋ 新增战役");render(editor,320,240,output.resolve("campaign-detail-320.png"));
        var profile=d.deepCopy();profile.addProperty("name","MIRinn");profile.add("collections",com.google.gson.JsonParser.parseString("{\"medal\":1}"));profile.add("completed",com.google.gson.JsonParser.parseString("{\"school\":true}"));set(screen,"data",profile);set(screen,"view","profile");render(screen,640,360,output.resolve("campaign-profile-640.png"));
        com.cdp.codpattern.client.zombies.CampaignClient.vote=com.google.gson.JsonParser.parseString("{\"token\":\"vote\",\"text\":\"老人知道出城的道路，你们决定怎么做？\",\"round\":0,\"seconds\":25,\"decider\":true,\"selected\":\"save\",\"options\":[{\"id\":\"save\",\"name\":\"救下老人，带他前往安全屋\"},{\"id\":\"leave\",\"name\":\"先寻找其他出口\"}]}").getAsJsonObject();screen.showVote();render(screen,640,360,output.resolve("campaign-vote-640.png"));render(screen,320,240,output.resolve("campaign-vote-320.png"));com.cdp.codpattern.client.zombies.CampaignClient.vote=new com.google.gson.JsonObject();
    }
    private static void delayedCampaignVoteReply(Path output)throws Exception{
        var cls=com.cdp.codpattern.client.zombies.CampaignClient.class;var pending=cls.getDeclaredField("polling");pending.setAccessible(true);var since=cls.getDeclaredField("pollingAt");since.setAccessible(true);var due=cls.getDeclaredMethod("pollDue",int.class);due.setAccessible(true);var newer=java.util.UUID.randomUUID();pending.set(null,newer);since.setInt(null,100);if((boolean)due.invoke(null,120)||(boolean)due.invoke(null,280)||!(boolean)due.invoke(null,300))throw new AssertionError("Pending poll is not overwritten every second, but timeout allows retry");
        var response=com.google.gson.JsonParser.parseString("{\"campaignPage\":true,\"view\":\"poll\",\"vote\":{\"token\":\"delayed-next-chapter\",\"round\":0,\"continuation\":true,\"text\":\"第一关已完成，是否继续第二关？\",\"seconds\":30,\"decider\":true,\"selected\":\"\",\"options\":[{\"id\":\"continue\",\"name\":\"继续下一关\"},{\"id\":\"stop\",\"name\":\"结束本次游玩，保留存档\"}]}}").getAsJsonObject();Minecraft.getInstance().setScreen(null);var packet=new com.cdp.codpattern.app.zombies.npc.ZombiesNpcDialogueNetwork.EditorReply(java.util.UUID.randomUUID(),response.toString());com.cdp.codpattern.client.zombies.CampaignClient.accept(packet);var screen=Minecraft.getInstance().screen;if(!(screen instanceof CampaignScreen)||!get(screen,"view").equals("vote")||!newer.equals(pending.get(null)))throw new AssertionError("Delayed/pushed vote response opens voting without matching latest poll token or discarding newer in-flight poll");render(screen,640,360,output.resolve("continuation-auto-push-640.png"));render(screen,320,240,output.resolve("continuation-auto-push-320.png"));com.cdp.codpattern.client.zombies.CampaignClient.accept(packet);if(Minecraft.getInstance().screen!=screen)throw new AssertionError("Repeated status update must not reopen same vote screen");com.cdp.codpattern.client.zombies.CampaignClient.dismissVote();Minecraft.getInstance().setScreen(null);com.cdp.codpattern.client.zombies.CampaignClient.showRoomPrompts();if(Minecraft.getInstance().screen instanceof CampaignScreen closed&&get(closed,"view").equals("vote"))throw new AssertionError("Dismissed same-round vote remains dismissed");
        var editor=new CampaignScreen(null,true);Minecraft.getInstance().setScreen(editor);response.getAsJsonObject("vote").addProperty("token","deferred-next-chapter");com.cdp.codpattern.client.zombies.CampaignClient.accept(new com.cdp.codpattern.app.zombies.npc.ZombiesNpcDialogueNetwork.EditorReply(java.util.UUID.randomUUID(),response.toString()));if(Minecraft.getInstance().screen!=editor)throw new AssertionError("Authoring screen is not interrupted by pushed vote");Minecraft.getInstance().setScreen(null);com.cdp.codpattern.client.zombies.CampaignClient.showRoomPrompts();if(!(Minecraft.getInstance().screen instanceof CampaignScreen voteScreen)||!get(voteScreen,"view").equals("vote"))throw new AssertionError("Cached vote displays once editor closes without requiring another network response");
        com.cdp.codpattern.client.zombies.CampaignClient.vote=new com.google.gson.JsonObject();pending.set(null,null);since.setInt(null,0);for(String name:List.of("offeredVote","dismissedVote")){var f=cls.getDeclaredField(name);f.setAccessible(true);f.set(null,"");}Minecraft.getInstance().setScreen(null);
    }

    @SuppressWarnings("unchecked") private static void campaignCanvasScreens(Path output)throws Exception{
        var screen=new CampaignCanvasScreen(null,"学校");var definition=com.google.gson.JsonParser.parseString("{\"version\":1,\"campaigns\":[{\"id\":\"story\",\"name\":\"失落之城\",\"chapters\":[{\"id\":\"a\",\"name\":\"品学楼\",\"map\":\"学校\"},{\"id\":\"b\",\"name\":\"旧城区\",\"map\":\"旧城\"}]}],\"items\":[{\"id\":\"letter\",\"name\":\"盖章通行证\",\"description\":\"老人留下的纪念信件\",\"item\":\"minecraft:paper\"}],\"tasks\":[{\"id\":\"escape\",\"name\":\"前往撤离点\",\"description\":\"找到安全出口\"}]}").getAsJsonObject();
        definition.add("states",com.google.gson.JsonParser.parseString("[{\"id\":\"letter_read\",\"name\":\"已读过密信\"}]"));definition.add("events",com.google.gson.JsonParser.parseString("[{\"id\":\"arrive\",\"name\":\"抵达安全屋\",\"chapter\":\"a\",\"effects\":[]}]"));definition.add("collections",com.google.gson.JsonParser.parseString("[{\"id\":\"medal\",\"name\":\"通关纪念枪\",\"item\":\"minecraft:diamond\"}]"));
        var config=com.cdp.codpattern.app.zombies.campaign.CampaignStore.GSON.toJsonTree(com.cdp.codpattern.app.zombies.campaign.CampaignStore.GSON.fromJson(definition,com.cdp.codpattern.app.zombies.campaign.CampaignDefinition.class)).getAsJsonObject();set(screen,"config",config);set(screen,"campaign","story");var maps=new com.google.gson.JsonObject();var drafts=(java.util.Map<String,ZombiesNpcEditorDraft>)get(screen,"drafts");for(String map:List.of("学校","旧城")){var d=new ZombiesNpcEditorDraft(fixture());ZombiesNpcSharedCanvas.ensure(d);drafts.put(map,d);var row=new com.google.gson.JsonObject();row.addProperty("editable",true);row.addProperty("issue","");row.addProperty("dimension","minecraft:overworld");row.add("barriers",new com.google.gson.JsonArray());row.add("events",new com.google.gson.JsonArray());maps.add(map,row);}set(screen,"maps",maps);
        for(String method:List.of("ensure","buildSections")){var m=CampaignCanvasScreen.class.getDeclaredMethod(method);m.setAccessible(true);m.invoke(screen);}
        var first=screen.sections().get(0);var graph=new ZombiesNpcGraphScreen(first.owner(),screen,first.scope());set(screen,"graph",graph);for(var section:screen.sections())section.owner().workspaceParent(graph);
        render(graph,1280,720,output.resolve("campaign-canvas-1280.png"));render(graph,640,360,output.resolve("campaign-canvas-640.png"));render(graph,320,240,output.resolve("campaign-canvas-320.png"));
        coldWorkspacePropertiesAndSaveDiagnostics(screen,graph,output);config=(com.google.gson.JsonObject)get(screen,"config");
        if(screen.chapterRoutes().size()!=1||!screen.chapterRoutes().get(0).from().map().equals("学校")||!screen.chapterRoutes().get(0).to().map().equals("旧城"))throw new AssertionError("Chapter arrows must follow authored campaign order");
        screen.flowSettings();var flowProperties=Minecraft.getInstance().screen;render(flowProperties,640,360,output.resolve("campaign-authoring-order-640.png"));button(flowProperties,"第 1 章：品学楼");button(flowProperties,"第 2 章：旧城区");press(flowProperties,"删除这份战役配置");if(!(Minecraft.getInstance().screen instanceof net.minecraft.client.gui.screens.ConfirmScreen))throw new AssertionError("Campaign definition deletion needs confirmation");render(Minecraft.getInstance().screen,640,360,output.resolve("campaign-delete-config-confirm-640.png"));Minecraft.getInstance().screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE,0,0);screen.flowSettings();flowProperties=Minecraft.getInstance().screen;render(flowProperties,320,240,output.resolve("campaign-authoring-order-320.png"));flowProperties.onClose();
        var move=CampaignCanvasScreen.class.getDeclaredMethod("moveChapter",com.google.gson.JsonObject.class,int.class);move.setAccessible(true);move.invoke(screen,screen.chapters().get(1),-1);if(!screen.chapterRoutes().get(0).from().map().equals("旧城"))throw new AssertionError("Reordering chapters updates actual route arrows");move.invoke(screen,screen.chapters().get(0),1);graph.workspaceChanged();
        var index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");var from=index.values().stream().filter(r->r.scope().equals(first.scope())&&r.node().get("type").getAsString().equals("ACTION")).findFirst().orElseThrow();var target=index.values().stream().filter(r->!r.scope().isBlank()&&!r.scope().equals(first.scope())&&r.node().get("type").getAsString().equals("ACTION")).findFirst().orElseThrow();
        if(index.keySet().stream().filter(k->k.endsWith("/node_2")).count()!=2)throw new AssertionError("Map scope must distinguish identical NPC/rule/node IDs");
        set(graph,"source",from.key());set(graph,"port","next");var wire=ZombiesNpcGraphScreen.class.getDeclaredMethod("wire",com.google.gson.JsonObject.class);wire.setAccessible(true);wire.invoke(graph,target.node());if(screen.links().size()!=1)throw new AssertionError("Original NPC output creates cross-map prerequisite");
        render(graph,1280,720,output.resolve("campaign-wire-1280.png"));
        var item=screen.resourceNodes().stream().filter(n->CampaignCanvasScreen.str(n,"_key").equals("item:letter")).findFirst().orElseThrow();set(graph,"selected","_loose/"+CampaignCanvasScreen.str(item,"id"));
        graph.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_C,0,org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL);graph.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_V,0,org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL);
        if(screen.resourceNodes().stream().filter(n->CampaignCanvasScreen.str(n,"_key").equals("item:letter")).count()!=2)throw new AssertionError("Ctrl+C/V creates independently positioned resource reference");
        var copies=screen.resourceNodes().stream().filter(n->CampaignCanvasScreen.str(n,"_key").equals("item:letter")).toList();if(copies.get(0).get("x").equals(copies.get(1).get("x"))&&copies.get(0).get("y").equals(copies.get(1).get("y")))throw new AssertionError("Pasted reference has its own canvas position");
        screen.connect(first.scope(),new ZombiesNpcSharedCanvas.Ref(null,copies.get(0)),"reference",first.scope(),from);graph.refresh();index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");from=index.get(from.key());var action=from.node().getAsJsonObject("action");action.addProperty("count",7);screen.nativePropertiesClosed(first.scope());if(screen.links().stream().noneMatch(l->CampaignCanvasScreen.str(l,"kind").equals("ITEM")&&CampaignCanvasScreen.str(l,"count").equals("7")))throw new AssertionError("Detailed action properties propagate bound quantity");
        graph.refresh();index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");from=index.get(from.key());var branch=ZombiesNpcGraphDraft.add(from.flow().rule(),com.cdp.codpattern.app.zombies.npc.ZombiesNpcGraph.Type.BRANCH,400,260,null);graph.refresh();index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");var resource=index.values().stream().filter(r->r.node().has("_key")&&CampaignCanvasScreen.str(r.node(),"_key").equals("item:letter")).findFirst().orElseThrow();var branchRef=index.values().stream().filter(r->r.node()==branch).findFirst().orElseThrow();set(graph,"source",resource.key());set(graph,"port","reference");wire.invoke(graph,branchRef.node());
        if(screen.links().stream().noneMatch(l->CampaignCanvasScreen.str(l,"kind").equals("ITEM")))throw new AssertionError("Dedicated item binding saved");
        var tests=first.owner().graphDraft().options().toString();if(!tests.contains("CAMPAIGN_ITEM")||!tests.contains("item:letter"))throw new AssertionError("Item block defaults to per-save warehouse ownership condition");
        render(graph,1280,720,output.resolve("campaign-item-socket-1280.png"));
        index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");var giver=index.values().stream().filter(r->!r.node().has("_resource")&&r.node().has("action")&&CampaignCanvasScreen.str(r.node().getAsJsonObject("action"),"kind").equals("GIVE_ITEM")&&r.scope().equals(first.scope())).findFirst().orElseThrow();var itemRef=index.values().stream().filter(r->r.node().has("_key")&&CampaignCanvasScreen.str(r.node(),"_key").equals("item:letter")).findFirst().orElseThrow();screen.connect(first.scope(),giver,"item","",itemRef);graph.refresh();index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");giver=index.get(giver.key());var portMethod=ZombiesNpcGraphScreen.class.getDeclaredMethod("ports",com.google.gson.JsonObject.class);portMethod.setAccessible(true);if(!((List<?>)portMethod.invoke(graph,giver.node())).contains("item"))throw new AssertionError("GIVE action has separate outgoing item reference port");String giveId=CampaignCanvasScreen.str(giver.node(),"id");if(screen.links().stream().noneMatch(l->CampaignCanvasScreen.str(l,"kind").equals("ITEM")&&CampaignCanvasScreen.str(l,"to").endsWith(giveId)))throw new AssertionError("Outgoing visual reference compiles same item data without extra prerequisite");render(graph,1280,720,output.resolve("campaign-give-reference-output-1280.png"));

        screen.editResource(item);var properties=Minecraft.getInstance().screen;render(properties,320,240,output.resolve("campaign-item-properties-320.png"));var fields=properties.children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox).map(c->(net.minecraft.client.gui.components.EditBox)c).toList();if(fields.stream().noneMatch(c->c.getMessage().getString().contains("物品数据")))throw new AssertionError("Item data field must be visible");fields.stream().filter(c->c.getMessage().getString().equals("中文名称")).findFirst().orElseThrow().setValue("老人留下的钥匙");properties.onClose();if(!config.getAsJsonArray("items").get(0).getAsJsonObject().get("name").getAsString().equals("老人留下的钥匙"))throw new AssertionError("Edit shared definition");
        for(String kind:List.of("state","collection")){var resourceNode=screen.resourceNodes().stream().filter(n->screen.resourceKind(n).equals(kind)).findFirst().orElseThrow();screen.editResource(resourceNode);var sheet=Minecraft.getInstance().screen;render(sheet,320,240,output.resolve("campaign-resource-"+kind+"-320.png"));if(sheet.children().stream().noneMatch(c->c instanceof net.minecraft.client.gui.components.EditBox box&&box.getMessage().getString().equals("中文名称")))throw new AssertionError("Each resource keeps meaningful editable information");sheet.onClose();if(kind.equals("collection")){var portsMethod=ZombiesNpcGraphScreen.class.getDeclaredMethod("ports",com.google.gson.JsonObject.class);portsMethod.setAccessible(true);if(!((List<?>)portsMethod.invoke(graph,resourceNode)).isEmpty())throw new AssertionError("Account reward must not expose a misleading story-condition output");}}
        graph.refresh();index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");var beforeCheck=index.get(from.key());var checkItem=index.values().stream().filter(r->r.node().has("_key")&&CampaignCanvasScreen.str(r.node(),"_key").equals("item:letter")).findFirst().orElseThrow();beforeCheck.node().addProperty("next","");screen.connect(beforeCheck.scope(),beforeCheck,"next","",checkItem);if(CampaignCanvasScreen.str(beforeCheck.node(),"next").isBlank()||screen.links().stream().noneMatch(l->CampaignCanvasScreen.str(l,"kind").equals("CHECK")))throw new AssertionError("Inline item predicate keeps local execution connected, without turning it into a grant");render(graph,1280,720,output.resolve("campaign-inline-item-predicate-1280.png"));
        for(var n:List.copyOf(screen.resourceNodes()))if(CampaignCanvasScreen.str(n,"_key").equals("item:letter"))screen.deleteResource(n);
        var persisted=com.cdp.codpattern.app.zombies.campaign.CampaignStore.GSON.toJsonTree(com.cdp.codpattern.app.zombies.campaign.CampaignStore.GSON.fromJson(config,com.cdp.codpattern.app.zombies.campaign.CampaignDefinition.class)).getAsJsonObject();set(screen,"config",persisted);var ensure=CampaignCanvasScreen.class.getDeclaredMethod("ensure");ensure.setAccessible(true);ensure.invoke(screen);if(screen.resourceNodes().stream().anyMatch(n->CampaignCanvasScreen.str(n,"_key").equals("item:letter")))throw new AssertionError("Deleted last reference must not reappear on reload");
        render(graph,640,360,output.resolve("campaign-flat-resources-640.png"));
        String assignedSnapshot=screen.snapshot();persisted.getAsJsonArray("campaigns").asList().clear();var rebuild=CampaignCanvasScreen.class.getDeclaredMethod("buildSections");rebuild.setAccessible(true);rebuild.invoke(screen);graph.workspaceChanged();render(graph,640,360,output.resolve("npc-unassigned-map-640.png"));var unassigned=((java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index")).values().stream().filter(r->r.flow()!=null&&r.node().has("action")).findFirst().orElseThrow();screen.removeNode(unassigned.scope(),unassigned);screen.unlinkPort(unassigned.scope(),unassigned,"next");screen.restore(assignedSnapshot);graph.workspaceChanged();
        milestoneAttachmentUi(screen,graph,output);
        npcInitializationAndMapEventUi(screen,graph,output);
        for(var draft:((java.util.Map<String,ZombiesNpcEditorDraft>)get(screen,"drafts")).values())draft.npcs().asList().clear();graph.refresh();var fit=ZombiesNpcGraphScreen.class.getDeclaredMethod("fit");fit.setAccessible(true);fit.invoke(graph);render(graph,640,360,output.resolve("campaign-empty-map-route-640.png"));if(screen.chapterRoutes().size()!=1)throw new AssertionError("Chapter connections exist before NPCs are placed");
        if(screen.resourceNodes().stream().anyMatch(n->List.of("task","event").contains(screen.resourceKind(n))))throw new AssertionError("Retired task/event resources must not appear in authoring canvas");screen.menu(first.scope());var menu=Minecraft.getInstance().screen;render(menu,640,360,output.resolve("campaign-simplified-resource-menu-640.png"));if(menu.children().stream().anyMatch(c->c instanceof net.minecraft.client.gui.components.Button button&&(button.getMessage().getString().contains("战役任务")||button.getMessage().getString().contains("战役事件"))))throw new AssertionError("Retired resource creation must not remain in menu");



    }


    @SuppressWarnings("unchecked") private static void coldWorkspacePropertiesAndSaveDiagnostics(CampaignCanvasScreen screen,ZombiesNpcGraphScreen graph,Path output)throws Exception{
        String before=screen.snapshot();var index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");var action=index.values().stream().filter(r->r.flow()!=null&&r.node().has("action")&&!r.scope().equals(graph.currentScope())).findFirst().orElseThrow();set(graph,"selected",action.key());var properties=ZombiesNpcGraphScreen.class.getDeclaredMethod("properties");properties.setAccessible(true);properties.invoke(graph);var owner=Minecraft.getInstance().screen;if(!(owner instanceof ZombiesNpcDeployScreen)||get(owner,"graphReturn")!=graph)throw new AssertionError("First property open works before backing NPC screen has ever been initialized");render(owner,640,360,output.resolve("cold-npc-properties-first-open-640.png"));owner.onClose();if(Minecraft.getInstance().screen!=graph)throw new AssertionError("Cold property page returns to original canvas");
        graph.refresh();index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");action=index.get(action.key());var rule=action.flow().rule();var entry=action.flow().entry();String previous=CampaignCanvasScreen.str(entry,"next");var branch=ZombiesNpcGraphDraft.add(rule,com.cdp.codpattern.app.zombies.npc.ZombiesNpcGraph.Type.BRANCH,200,220,null);entry.addProperty("next",CampaignCanvasScreen.str(branch,"id"));branch.addProperty("next",previous);var test=branch.getAsJsonObject("condition").getAsJsonArray("tests").get(0).getAsJsonObject();test.addProperty("kind","NPC_STATE");test.addProperty("item","alive");test.addProperty("reference","");graph.refresh();String dirty=screen.snapshot();screen.save();if(!screen.message().contains("检查人物")||!screen.message().contains(CampaignCanvasScreen.str(branch,"id"))||!screen.snapshot().equals(dirty)||!get(graph,"selected").toString().endsWith("/"+CampaignCanvasScreen.str(branch,"id"))||get(screen,"pending")!=null)throw new AssertionError("Missing target fails locally, focuses exact branch, preserves all unsaved work, sends no save request");render(graph,1280,720,output.resolve("save-diagnostic-missing-person-1280.png"));
        test.addProperty("reference",CampaignCanvasScreen.str(action.flow().npc(),"id"));screen.save();if(!screen.message().contains("不满足"))throw new AssertionError("After choosing target save identifies missing false output");render(graph,640,360,output.resolve("save-diagnostic-missing-false-output-640.png"));
        var end=action.flow().nodes().stream().filter(n->CampaignCanvasScreen.str(n,"type").equals("END")).findFirst().orElseThrow();branch.addProperty("onFalse",CampaignCanvasScreen.str(end,"id"));var parse=com.cdp.codpattern.app.zombies.npc.ZombiesNpcDraftValidation.parse(action.scope(),screen.section(action.scope()).owner().graphDraft().options());if(parse.npcs().isEmpty())throw new AssertionError("Repair retains complete usable graph");
        var entryKey=action.flow().key()+"/"+CampaignCanvasScreen.str(entry,"id");set(graph,"selected",entryKey);render(graph,640,360,output.resolve("trigger-conversion-before-rejection-640.png"));press(graph,net.minecraft.network.chat.Component.translatable("gui.codpattern.zombies.npc.trigger.INTERACT").getString()+" ▾");var picker=Minecraft.getInstance().screen;render(picker,640,360,output.resolve("trigger-conversion-picker-640.png"));press(picker,"生成前初始化");if(CampaignCanvasScreen.str(rule,"trigger").equals("INITIAL")||!get(graph,"message").toString().contains("生成前初始化"))throw new AssertionError("UI rejects incompatible trigger before mutation with useful message");render(graph,640,360,output.resolve("trigger-conversion-rejected-readable-640.png"));
        screen.restore(before);graph.workspaceChanged();set(graph,"message","");set(screen,"message","");
    }

    @SuppressWarnings("unchecked") private static void npcInitializationAndMapEventUi(CampaignCanvasScreen screen,ZombiesNpcGraphScreen graph,Path output)throws Exception{
        String before=screen.snapshot();var section=screen.sections().get(0);var selectScope=ZombiesNpcGraphScreen.class.getDeclaredMethod("selectScope",String.class);selectScope.setAccessible(true);selectScope.invoke(graph,section.scope());section.owner().graphSelect(0,0);
        render(section.owner(),640,360,output.resolve("npc-basic-restored-640.png"));button(section.owner(),net.minecraft.network.chat.Component.translatable("gui.codpattern.zombies.npc.add_npc").getString());render(section.owner(),320,240,output.resolve("npc-basic-restored-320.png"));
        var save=CampaignCanvasScreen.class.getDeclaredMethod("saveActor",CampaignCanvasScreen.Section.class);save.setAccessible(true);save.invoke(screen,section);var picker=Minecraft.getInstance().screen;render(picker,640,360,output.resolve("npc-save-character-picker-640.png"));var npc=section.owner().graphDraft().npcs().get(0).getAsJsonObject();String caption=CampaignCanvasScreen.str(npc.getAsJsonObject("appearance"),"name")+" ["+CampaignCanvasScreen.str(npc,"id")+"]";press(picker,caption);if(screen.actorReferences().size()!=1||screen.resourceNodes().stream().anyMatch(n->screen.resourceKind(n).equals("actor")))throw new AssertionError("Save creates reusable character identity without NPC resource block");String actor=screen.actorReferences().get(0);save.invoke(screen,section);picker=Minecraft.getInstance().screen;render(picker,640,360,output.resolve("npc-update-character-picker-640.png"));press(picker,caption);if(screen.actorReferences().size()!=1||!screen.actorReferences().get(0).equals(actor))throw new AssertionError("Updating saved NPC keeps stable history identity");
        int count=section.owner().graphDraft().npcs().size();screen.chooseNpc(section.scope(),i->section.owner().graphSelect(i,0));picker=Minecraft.getInstance().screen;render(picker,640,360,output.resolve("npc-character-library-640.png"));if(!((List<String>)get(picker,"options")).contains("profile:"+actor.substring(6)))throw new AssertionError("NPC selector exposes saved character alongside local NPCs and create-new entry");picker.onClose();if(section.owner().graphDraft().npcs().size()!=count)throw new AssertionError("Saving/selecting library does not implicitly place NPC");
        screen.chooseNpc(section.scope(),i->section.owner().graphSelect(i,0));picker=Minecraft.getInstance().screen;render(picker,640,360,output.resolve("npc-library-already-placed-switch-640.png"));press(picker,"已在本关，点击切换 · "+CampaignCanvasScreen.str(npc.getAsJsonObject("appearance"),"name"));if(section.owner().graphDraft().npcs().size()!=count||section.owner().graphNpc()!=npc)throw new AssertionError("Clicking reuse for existing local character selects it without adding a copy or requiring placement");
        var other=screen.sections().stream().filter(v->!v.scope().equals(section.scope())).findFirst().orElseThrow();int prior=other.owner().graphDraft().npcs().size();var placed=screen.placeActorAt(other,actor.substring(6),new com.cdp.codpattern.app.zombies.npc.ZombiesNpcConfig.Position(12,64,18,30));var localRule=other.owner().graphDraft().addRule(placed);ZombiesNpcGraphDraft.ensure(localRule);String preserved=placed.toString();var again=screen.placeActorAt(other,actor.substring(6),new com.cdp.codpattern.app.zombies.npc.ZombiesNpcConfig.Position(99,70,99,0));if(again!=placed||other.owner().graphDraft().npcs().size()!=prior+1||!placed.toString().equals(preserved))throw new AssertionError("Cross-chapter placement creates once; repeated reuse preserves original position and local rules");
        other.owner().graphSelect(prior,0);render(other.owner(),640,360,output.resolve("npc-remove-local-copy-640.png"));press(other.owner(),net.minecraft.network.chat.Component.translatable("gui.codpattern.zombies.npc.delete_npc").getString());if(other.owner().graphDraft().npcs().size()!=prior||screen.actorReferences().size()!=1||com.cdp.codpattern.app.zombies.campaign.CampaignDefinition.parseDraft((com.google.gson.JsonObject)get(screen,"config")).chapter(other.chapter()).actors().containsKey(CampaignCanvasScreen.str(placed,"id")))throw new AssertionError("Deleting a local copy clears its chapter binding while keeping saved character profile");
        render(section.owner(),640,360,output.resolve("npc-library-before-rename-640.png"));var npcIdBox=section.owner().children().stream().filter(c->c instanceof net.minecraft.client.gui.components.EditBox box&&box.getMessage().getString().equals(net.minecraft.network.chat.Component.translatable("gui.codpattern.zombies.npc.id").getString())).map(c->(net.minecraft.client.gui.components.EditBox)c).findFirst().orElseThrow();String renamed=CampaignCanvasScreen.str(npc,"id")+"_renamed";npcIdBox.setValue(renamed);if(!screen.actorReferences().get(0).equals(actor))throw new AssertionError("Changing local NPC ID preserves library identity");var def=com.cdp.codpattern.app.zombies.campaign.CampaignDefinition.parseDraft(((com.google.gson.JsonObject)get(screen,"config")));if(!def.chapter(section.chapter()).actors().get(renamed).equals(actor.substring(6)))throw new AssertionError("Basic-page NPC rename follows stable actor binding and canvas endpoints");
        var addInitial=CampaignCanvasScreen.class.getDeclaredMethod("addInitial",String.class);addInitial.setAccessible(true);addInitial.invoke(screen,section.scope());graph.workspaceChanged();render(graph,1280,720,output.resolve("npc-before-spawn-initialization-1280.png"));if(section.owner().graphDraft().validated().npcs().get(0).rules().stream().filter(r->r.trigger()==com.cdp.codpattern.app.zombies.npc.ZombiesNpcConfig.Trigger.INITIAL).count()!=1)throw new AssertionError("Initialization is a separately validated pre-spawn chain");addInitial.invoke(screen,section.scope());if(section.owner().graphDraft().validated().npcs().get(0).rules().stream().filter(r->r.trigger()==com.cdp.codpattern.app.zombies.npc.ZombiesNpcConfig.Trigger.INITIAL).count()!=1)throw new AssertionError("Initialization menu reselects existing chain instead of adding duplicate entry");
        var scenarios=(java.util.Map<String,com.google.gson.JsonObject>)get(screen,"scenarios");var scenario=ZombiesNpcRepository.GSON.toJsonTree(com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig.empty()).getAsJsonObject();scenario.getAsJsonArray("events").add(com.google.gson.JsonParser.parseString("{\"id\":\"open_road\",\"name\":\"打开撤离道路\",\"automatic\":true,\"minWave\":1,\"rule\":\"\",\"regions\":[],\"weather\":\"RAIN\"}"));scenarios.put(section.map(),scenario);graph.refresh();var index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");var event=index.values().stream().filter(r->CampaignCanvasScreen.isMapEvent(r.node())).findFirst().orElseThrow();if(event.flow()!=null||!event.scope().equals(section.scope()))throw new AssertionError("Map event belongs to chapter outside any NPC rule");var initRef=index.values().stream().filter(r->r.scope().equals(section.scope())&&r.flow()!=null&&CampaignCanvasScreen.str(r.node(),"type").equals("ENTRY")&&CampaignCanvasScreen.str(r.flow().rule(),"trigger").equals("INITIAL")).findFirst().orElseThrow();var initialRule=initRef.flow().rule();var endId=CampaignCanvasScreen.str(initialRule.getAsJsonObject("graph").getAsJsonArray("nodes").get(1).getAsJsonObject(),"id");var dialogue=new com.google.gson.JsonObject();dialogue.addProperty("kind","DIALOGUE");dialogue.addProperty("text","生成后继续聊天");var continued=ZombiesNpcGraphDraft.add(initialRule,com.cdp.codpattern.app.zombies.npc.ZombiesNpcGraph.Type.ACTION,300,200,dialogue);continued.addProperty("next",endId);initRef.node().addProperty("next",CampaignCanvasScreen.str(continued,"id"));graph.refresh();index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");event=index.values().stream().filter(r->CampaignCanvasScreen.isMapEvent(r.node())).findFirst().orElseThrow();var action=index.values().stream().filter(r->r.node()==continued).findFirst().orElseThrow();String next=CampaignCanvasScreen.str(action.node(),"next");set(graph,"source",action.key());set(graph,"port","dependency");var wire=ZombiesNpcGraphScreen.class.getDeclaredMethod("wire",com.google.gson.JsonObject.class);wire.setAccessible(true);wire.invoke(graph,event.node());if(!CampaignCanvasScreen.str(action.node(),"next").equals(next)||screen.links().stream().noneMatch(l->CampaignCanvasScreen.str(l,"to").equals(com.cdp.codpattern.app.zombies.campaign.CampaignCanvas.mapEvent(section.chapter(),"open_road"))&&CampaignCanvasScreen.str(l,"kind").equals("REQUIRE")))throw new AssertionError("Independent action completion socket gates map event while preserving ordinary continuation");render(graph,1280,720,output.resolve("map-event-independent-action-dependency-1280.png"));set(graph,"selected",initRef.key());render(graph,640,360,output.resolve("npc-entry-side-state-inspector-640.png"));press(graph,"满足时：沿用配置与历史状态");var statePicker=Minecraft.getInstance().screen;render(statePicker,640,360,output.resolve("npc-entry-side-state-picker-640.png"));press(statePicker,"出现并存活");if(!initRef.node().getAsJsonObject("initialization").getAsJsonObject("whenTrue").get("alive").getAsBoolean())throw new AssertionError("Initial state belongs directly to entry, with ordinary dialogue continuation");var ports=ZombiesNpcGraphScreen.class.getDeclaredMethod("ports",com.google.gson.JsonObject.class);ports.setAccessible(true);if(!((List<?>)ports.invoke(graph,initRef.node())).containsAll(List.of("next","onFalse")))throw new AssertionError("Initialization entry exposes affirmative and negative execution outlets");render(graph,1280,720,output.resolve("npc-entry-dual-outlets-1280.png"));
        index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");event=index.values().stream().filter(r->CampaignCanvasScreen.isMapEvent(r.node())).findFirst().orElseThrow();set(graph,"selected",event.key());var properties=ZombiesNpcGraphScreen.class.getDeclaredMethod("properties");properties.setAccessible(true);properties.invoke(graph);var editor=Minecraft.getInstance().screen;if(!(editor instanceof ZombiesScenarioScreen)||get(editor,"data")!=scenario)throw new AssertionError("Event block opens original full scenario editor bound to same working copy");render(editor,640,360,output.resolve("map-event-native-editor-from-canvas-640.png"));for(var child:editor.children())if(child instanceof net.minecraft.client.gui.components.EditBox box&&box.getMessage().getString().equals("事件名称"))box.setValue("NPC 完成动作后打开道路");if(!scenario.getAsJsonArray("events").get(0).getAsJsonObject().get("name").getAsString().equals("NPC 完成动作后打开道路"))throw new AssertionError("Native event editor edits live canvas draft");render(editor,320,240,output.resolve("map-event-native-editor-from-canvas-320.png"));press(editor,"返回逻辑画布");if(Minecraft.getInstance().screen!=graph)throw new AssertionError("Returning from event editor preserves workspace");
        screen.restore(before);graph.workspaceChanged();
    }

    @SuppressWarnings("unchecked") private static void milestoneAttachmentUi(CampaignCanvasScreen screen,ZombiesNpcGraphScreen graph,Path output)throws Exception{
        var index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");var host=index.values().stream().filter(r->r.flow()!=null&&r.node().has("action")).findFirst().orElseThrow();var state=screen.resourceNodes().stream().filter(n->CampaignCanvasScreen.str(n,"_key").equals("state:letter_read")).findFirst().orElseThrow();String instance=CampaignCanvasScreen.str(state,"_resource"),endpoint=screen.nodeEndpoint(host.scope(),host.flow(),host.node());double x=host.node().get("x").getAsDouble(),y=host.node().get("y").getAsDouble();screen.moveResource(state,x+350,y);set(graph,"zoom",.7);set(graph,"panX",70-x*.7);set(graph,"panY",40-y*.7);render(graph,1280,720,output.resolve("milestone-before-attachment-1280.png"));index=(java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index");var stateRef=index.values().stream().filter(r->CampaignCanvasScreen.str(r.node(),"_resource").equals(instance)).findFirst().orElseThrow();
        var sx=ZombiesNpcGraphScreen.class.getDeclaredMethod("sx",com.google.gson.JsonObject.class);sx.setAccessible(true);var sy=ZombiesNpcGraphScreen.class.getDeclaredMethod("sy",com.google.gson.JsonObject.class);sy.setAccessible(true);double zoom=(double)get(graph,"zoom");double ax=(double)sx.invoke(graph,stateRef.node())+80*zoom,ay=(double)sy.invoke(graph,stateRef.node())+10*zoom,bx=(double)sx.invoke(graph,host.node())+70*zoom,by=(double)sy.invoke(graph,host.node())+10*zoom;
        graph.mouseClicked(ax,ay,0);graph.mouseDragged(bx,by,0,bx-ax,by-ay);graph.mouseReleased(bx,by,0);var picker=Minecraft.getInstance().screen;if(picker==graph)throw new AssertionError("Dropping milestone reference onto native action must choose attachment outlet");render(picker,640,360,output.resolve("milestone-outlet-picker-640.png"));press(picker,"执行完成 / 继续");if(screen.resourceNodes().stream().anyMatch(n->CampaignCanvasScreen.str(n,"_resource").equals(instance)))throw new AssertionError("Attached reference must become tag instead of separate resource block");var badges=screen.badges(endpoint);var badge=badges.stream().filter(b->CampaignCanvasScreen.str(b,"_resource").equals(instance)).findFirst().orElseThrow();if(!CampaignCanvasScreen.str(badge,"port").equals("done"))throw new AssertionError("Tag owns selected outlet");render(graph,1280,720,output.resolve("milestone-attached-1280.png"));
        var badgeY=ZombiesNpcGraphScreen.class.getDeclaredMethod("badgeY",com.google.gson.JsonObject.class,int.class);badgeY.setAccessible(true);int bi=badges.indexOf(badge);double cx=(double)sx.invoke(graph,host.node())+60*zoom,cy=(double)sy.invoke(graph,host.node())+((int)badgeY.invoke(graph,host.node(),bi)+6)*zoom;graph.mouseClicked(cx,cy,0);graph.mouseReleased(cx,cy,0);if(get(graph,"selectedBadge")==null)throw new AssertionError("Attached milestone tag is independently selectable");graph.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_C,0,org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL);graph.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_V,0,org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL);var copy=screen.resourceNodes().stream().filter(n->CampaignCanvasScreen.str(n,"_key").equals("state:letter_read")).findFirst().orElseThrow();if(CampaignCanvasScreen.str(copy,"_resource").equals(instance))throw new AssertionError("Ctrl+C/V of attached tag produces independent reference to same identity");var future=screen.sections().stream().filter(section->!section.scope().equals(host.scope())).findFirst().orElseThrow();var flow=ZombiesNpcSharedCanvas.flows(future.owner().graphDraft()).get(0);screen.connect("",new ZombiesNpcSharedCanvas.Ref(null,copy),"reference",future.scope(),new ZombiesNpcSharedCanvas.Ref(flow,flow.entry(),future.scope()));graph.refresh();render(graph,1280,720,output.resolve("milestone-copied-prerequisite-1280.png"));
        var before=screen.snapshot();screen.detachAttachment(badge);graph.refresh();if(screen.resourceNodes().stream().noneMatch(n->CampaignCanvasScreen.str(n,"_resource").equals(instance)))throw new AssertionError("Detach restores original reference while preserving copied prerequisite");screen.restore(before);graph.workspaceChanged();if(screen.badges(endpoint).stream().noneMatch(b->CampaignCanvasScreen.str(b,"_resource").equals(instance)))throw new AssertionError("Undo snapshot restores attachment identity and target");var renewed=((java.util.Map<String,ZombiesNpcSharedCanvas.Ref>)get(graph,"index")).get(host.key());var px=ZombiesNpcGraphScreen.class.getDeclaredMethod("px",com.google.gson.JsonObject.class);px.setAccessible(true);var py=ZombiesNpcGraphScreen.class.getDeclaredMethod("py",com.google.gson.JsonObject.class);py.setAccessible(true);set(graph,"zoom",1.0);set(graph,"panX",150-(double)px.invoke(graph,renewed.node()));set(graph,"panY",60-(double)py.invoke(graph,renewed.node()));render(graph,1280,720,output.resolve("milestone-attached-detail-1280.png"));// Complete the branch deliberately left unfinished by the earlier item-socket editing exercise.
        var unfinished=ZombiesNpcGraphDraft.find(renewed.flow().rule(),"node_7");if(unfinished!=null){unfinished.addProperty("next","node_3");unfinished.addProperty("onFalse","node_3");}
        var candidate=com.cdp.codpattern.app.zombies.campaign.CampaignDefinition.parseDraft((com.google.gson.JsonObject)get(screen,"config"));var programs=new java.util.HashMap<String,ZombiesNpcConfig>();for(var section:screen.sections())programs.put(section.map(),section.owner().graphDraft().validated());candidate.canvas().validateNodes(candidate,programs);
    }

    private static void press(Screen screen, String caption) {
        button(screen, caption).onPress();
    }
    private static net.minecraft.client.gui.components.Button button(Screen screen, String caption) {
        return screen.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.Button)
                .map(child -> (net.minecraft.client.gui.components.Button) child)
                .filter(button -> button.getTooltip() != null && (button.getMessage().getString().equals(caption)
                        || button.getMessage().getString().equals(Minecraft.getInstance().font.plainSubstrByWidth(caption, Math.max(8, button.getWidth() - 8)))))
                .findFirst().orElseThrow(() -> new AssertionError("Missing button " + caption));
    }
    private static void render(Screen screen, int width, int height, Path file) throws Exception {
        Minecraft client = Minecraft.getInstance();
        screen.init(client, width, height);
        for (var child : screen.children()) if (child instanceof AbstractWidget widget) {
            if (widget.getX() < 0 || widget.getY() < 0 || widget.getX() + widget.getWidth() > width || widget.getY() + widget.getHeight() > height) {
                throw new AssertionError("Widget outside viewport " + widget.getMessage().getString());
            }
        }
        var target = new TextureTarget(width, height, true, Minecraft.ON_OSX);
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        try {
            target.setClearColor(0, 0, 0, 1); target.clear(Minecraft.ON_OSX); target.bindWrite(true);
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, width, height, 0, 1000, 3000), VertexSorting.ORTHOGRAPHIC_Z);
            modelView.setIdentity(); modelView.translate(0, 0, -2000); RenderSystem.applyModelViewMatrix();
            // Off-screen targets use logical pixels; the real window's GUI scale must not scale scissor rectangles.
            var graphics = new GuiGraphics(client, client.renderBuffers().bufferSource()) {
                @Override public void enableScissor(int left, int top, int right, int bottom) {
                    flush(); RenderSystem.enableScissor(left, height - bottom, right - left, bottom - top);
                }
                @Override public void disableScissor() { flush(); RenderSystem.disableScissor(); }
            };
            screen.render(graphics, 0, 0, 0); graphics.flush();
            try (var image = Screenshot.takeScreenshot(target)) {
                if(file.getFileName().toString().equals("shared-canvas-1280.png")){
                    boolean visible=false;
                    for(int x=432;x<=438;x++)for(int y=216;y<=222;y++){int pixel=image.getPixelRGBA(x,y);if(((pixel>>8)&255)>150&&(pixel&255)>50)visible=true;}
                    if(!visible)throw new AssertionError("Execution curve must render visibly between entry and action ports");
                }
                if(file.getFileName().toString().equals("zoom-20-1280.png")){
                    for(int x=128;x<136;x++)for(int y=125;y<135;y++){int pixel=image.getPixelRGBA(x,y);if(((pixel>>8)&255)>180&&(pixel&255)>50&&((pixel>>16)&255)>130)throw new AssertionError("Forward wires at 20% must not detour into oversized loops");}
                }
                if(file.getFileName().toString().startsWith("world-box-")){
                    int visible=0;
                    for(int x=0;x<width;x++)for(int y=0;y<height;y++){
                        int pixel=image.getPixelRGBA(x,y);if((pixel&0xFFFFFF)==0)continue;
                        visible++;if(x<85||x>240||y<60||y>210)throw new AssertionError("Selection box drifted with duplicated camera matrix");
                    }
                    if(visible<40)throw new AssertionError("Selection box did not render");
                }
                image.writeToFile(file);
                if(file.getFileName().toString().equals("coop-gun-choice-320.png")){int purple=0,gold=0;for(int x=16;x<210;x++)for(int y=62;y<122;y++){int p=image.getPixelRGBA(x,y),r=p&255,g=(p>>8)&255,b=(p>>16)&255;if(r>140&&b>150&&g<130)purple++;if(r>200&&g>100&&g<200&&b<100)gold++;}if(purple<30||gold<30)throw new AssertionError("Weapon cards must visibly show rarity colors: purple="+purple+", gold="+gold);}
                if(file.getFileName().toString().equals("custom-weapon-hud-320.png")){int pixel=image.getPixelRGBA(124,174),red=pixel&255,green=(pixel>>8)&255,blue=(pixel>>16)&255;if(red<45||blue<45||red<green+15||blue<green+15)throw new AssertionError("Custom HUD gradient must contain the synchronized magenta RGB");}
                if(file.getFileName().toString().equals("coop-wheel-320.png")){int p=image.getPixelRGBA(160,60);if(((p>>8)&255)<25)throw new AssertionError("Wheel geometry must render visibly");}
                image.writeToFile(file);renderCount++;
                if(file.getFileName().toString().equals("team-ping-through-wall-320.png")){int visible=0;for(int x=80;x<240;x++)for(int y=70;y<160;y++){int p=image.getPixelRGBA(x,y);if((p&255)>180&&((p>>8)&255)>150)visible++;}if(visible<8)throw new AssertionError("Team ping and distance must remain visible behind opaque geometry");}
            }
        } finally {
            modelView.popPose(); RenderSystem.applyModelViewMatrix(); RenderSystem.setProjectionMatrix(projection, sorting);
            target.destroyBuffers(); client.getMainRenderTarget().bindWrite(true);
        }
    }
}
