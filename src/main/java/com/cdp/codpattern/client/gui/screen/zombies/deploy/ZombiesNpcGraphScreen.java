package com.cdp.codpattern.client.gui.screen.zombies.deploy;

import com.cdp.codpattern.app.zombies.npc.*;
import com.google.gson.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import java.util.*;
import java.util.function.*;

/** Pan/zoom canvas; execution ports, not visual proximity, define the saved program. */
public final class ZombiesNpcGraphScreen extends Screen {
    private static final int NW = 170, NH = 88;
    private ZombiesNpcDeployScreen owner;
    private final CampaignCanvasScreen workspace;
    private String scope="", draggingMap="";
    private JsonObject selectedBadge;
    private String selected = "", source = "", port = "", message = "";
    private double panX = 15, panY = 25, zoom = .8;
    private int canvasRight, canvasBottom, inspectorX, inspectorWidth, inspectorScroll, testIndex;
    private boolean overlay, needsFit = true, panning;
    private String dragging = "";
    private double lastX, lastY;
    private long lastClick;
    private record History(String data, String npc, String rule, String selected, String scope) { }
    private final Deque<History> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final Map<String, ZombiesNpcSharedCanvas.Ref> index = new LinkedHashMap<>();
    private final Map<String,Integer> conversationStages=new HashMap<>();
    private final Map<JsonObject, ZombiesNpcSharedCanvas.Ref> contexts = new IdentityHashMap<>();
    private List<ZombiesNpcSharedCanvas.Flow> flows = List.of();
    private String draggingGroup = "";
    private final List<Consumer<Integer>> inspector = new ArrayList<>();
    private final List<Runnable> decorations = new ArrayList<>();
    private GuiGraphics graphics;
    private Button undoButton, redoButton;
    private int previousWidth, previousHeight;

    public ZombiesNpcGraphScreen(ZombiesNpcDeployScreen owner) { this(owner,null,""); }
    ZombiesNpcGraphScreen(ZombiesNpcDeployScreen owner,CampaignCanvasScreen workspace,String scope) { super(Component.translatable("gui.codpattern.zombies.npc.graph.title"));this.owner=owner;this.workspace=workspace;this.scope=scope; }
    void nativePropertiesClosed(){if(workspace!=null)workspace.nativePropertiesClosed(scope);}
    String currentScope(){return scope;}
    void focusIssue(ZombiesNpcDraftValidation.Issue issue){
        if(workspace!=null&&!issue.map.isBlank()){var section=workspace.sections().stream().filter(s->s.map().equals(issue.map)).findFirst().orElse(null);if(section!=null)selectScope(section.scope());}
        var ref=index.values().stream().filter(r->r.scope().equals(scope)&&r.flow()!=null&&value(r.flow().npc(),"id","").equals(issue.npc)&&value(r.flow().rule(),"id","").equals(issue.rule)&&(issue.node.isBlank()||value(r.node(),"id","").equals(issue.node))).findFirst().orElse(null);
        if(ref!=null){activate(ref.node());selected=ref.key();selectedBadge=null;source="";inspectorScroll=testIndex=0;overlay=false;focus();refresh();}
        message=workspace==null?issue.getMessage():"";
    }
    void selectWorkspaceNpc(String scope,int npc,int rule){selectScope(scope);owner.graphSelect(npc,rule);switchGraph();}
    void rememberWorkspace(){remember();}
    void workspaceChanged(){if(workspace!=null){var s=workspace.section(scope);if(s!=null)owner=s.owner();}refresh();}
    double[] centerWorld(){return new double[]{((canvasRight-8)/2.0-panX)/zoom,((canvasBottom-94)/2.0-panY)/zoom};}
    private void selectScope(String next){if(workspace==null)return;var s=workspace.section(next);if(s!=null){scope=next;owner=s.owner();}}
    private boolean mapEvent(JsonObject n){return CampaignCanvasScreen.isMapEvent(n);}
    private boolean dependencyOutput(JsonObject n){return workspace!=null&&!resource(n)&&value(n,"type","").equals("ACTION");}
    private boolean resource(JsonObject n){return n!=null&&CampaignCanvasScreen.isResource(n);}
    private String prefix(){return scope.isBlank()?"":scope+"::";}
    private List<String> nativePorts(JsonObject n){return resource(n)||mapEvent(n)?List.of():ZombiesNpcGraphDraft.ports(n);}
    private boolean itemOutput(JsonObject n){return workspace!=null&&n!=null&&!resource(n)&&!mapEvent(n)&&value(n,"type","").equals("ACTION")&&value(n.getAsJsonObject("action"),"kind","").equals("GIVE_ITEM");}
    private boolean itemInput(JsonObject n){return itemSocket(n)&&!itemOutput(n);}
    private boolean itemSocket(JsonObject n){return workspace!=null&&!resource(n)&&!mapEvent(n)&&(Set.of("BRANCH","AWAIT").contains(value(n,"type",""))||value(n,"type","").equals("ACTION")&&List.of("GIVE_ITEM","TAKE_ITEM").contains(value(n.getAsJsonObject("action"),"kind","")));}
    private double px(JsonObject n){return number(n,"x")+(workspace!=null&&!resource(n)?workspace.offset(contexts.get(n).scope())[0]:0);}
    private double py(JsonObject n){return number(n,"y")+(workspace!=null&&!resource(n)?workspace.offset(contexts.get(n).scope())[1]:0);}
    private void chooseMap(){choose("选择关卡",workspace.sections().stream().map(CampaignCanvasScreen.Section::scope).toList(),scope,k->workspace.section(k).map(),k->{selectScope(k);switchGraph();});}
    private static String tr(String key, Object... args) { return Component.translatable("gui.codpattern.zombies.npc." + key, args).getString(); }
    private static String value(JsonObject obj, String key, String fallback) { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : fallback; }
    private static double number(JsonObject obj, String key) { return obj.get(key).getAsDouble(); }
    private JsonObject rule() { return owner.graphRule(); }
    private JsonArray nodes() { return ZombiesNpcGraphDraft.nodes(rule()); }
    private String activeKey() { return rule() == null ? "" : prefix()+value(owner.graphNpc(), "id", "") + "." + value(rule(), "id", ""); }
    private String qualify(String id) { return id.contains("/") ? id : activeKey() + "/" + id; }
    private JsonObject node(String id) { var ref = index.get(qualify(id)); return ref == null ? null : ref.node(); }
    private String key(JsonObject n) { return contexts.get(n).key(); }
    private ZombiesNpcSharedCanvas.Flow flow(JsonObject n) { return contexts.get(n).flow(); }
    private void activate(JsonObject n) { selectScope(contexts.get(n).scope());var f = flow(n); if(f!=null)owner.graphSelect(f.npcIndex(), f.ruleIndex()); }
    private List<String> ports(JsonObject n) { if(mapEvent(n))return List.of("dependency");if(dependencyOutput(n)){var result=new ArrayList<>(ZombiesNpcGraphDraft.ports(n));if(itemOutput(n))result.add("item");result.add("dependency");return result;}return resource(n)?(workspace.resourceKind(n).equals("collection")?List.of():List.of("reference")):value(n,"type","").equals("END") && Boolean.parseBoolean(value(n,"complete","true")) && flow(n)!=null ? List.of("completed") : ZombiesNpcGraphDraft.ports(n); }
    private boolean editingInitial(){var n=node(selected);return n!=null&&flow(n)!=null&&value(flow(n).rule(),"trigger","").equals("INITIAL")&&(!ZombiesNpcGraphDraft.initializedEntry(flow(n).entry())||value(n,"type","").equals("ENTRY"));}
    private boolean editingAutomatic(){var n=node(selected);return n!=null&&flow(n)!=null&&!value(flow(n).rule(),"trigger","INTERACT").equals("INTERACT");}
    private boolean editable() { return owner.graphEditable()&&(workspace==null||!workspace.busy()); }
    private List<JsonObject> nodeList() { return index.values().stream().map(ZombiesNpcSharedCanvas.Ref::node).toList(); }
    void refresh() { if (minecraft != null) rebuildWidgets(); }

    @Override protected void init() {
        index.clear();contexts.clear();var allFlows=new ArrayList<ZombiesNpcSharedCanvas.Flow>();
        if(workspace==null){ZombiesNpcSharedCanvas.ensure(owner.graphDraft());allFlows.addAll(ZombiesNpcSharedCanvas.flows(owner.graphDraft()));}
        else for(var section:workspace.sections()){ZombiesNpcSharedCanvas.ensure(section.owner().graphDraft());for(var f:ZombiesNpcSharedCanvas.flows(section.owner().graphDraft()))allFlows.add(new ZombiesNpcSharedCanvas.Flow(f.npcIndex(),f.ruleIndex(),f.npc(),f.rule(),section.scope()));}
        flows=List.copyOf(allFlows);
        for(var f:flows)for(var n:f.nodes()){var ref=new ZombiesNpcSharedCanvas.Ref(f,n);index.put(ref.key(),ref);contexts.put(n,ref);}
        if(workspace==null){for(var e:owner.graphDraft().looseNodes()){var n=e.getAsJsonObject();var ref=new ZombiesNpcSharedCanvas.Ref(null,n);index.put(ref.key(),ref);contexts.put(n,ref);}}
        else {for(var section:workspace.sections())for(var e:section.owner().graphDraft().looseNodes()){var n=e.getAsJsonObject();var ref=new ZombiesNpcSharedCanvas.Ref(null,n,section.scope());index.put(ref.key(),ref);contexts.put(n,ref);}for(var n:workspace.mapEventNodes()){var ref=new ZombiesNpcSharedCanvas.Ref(null,n,value(n,"_scope",""));index.put(ref.key(),ref);contexts.put(n,ref);}for(var n:workspace.resourceNodes()){var ref=new ZombiesNpcSharedCanvas.Ref(null,n);index.put(ref.key(),ref);contexts.put(n,ref);}}
        canvasRight = width >= 620 && !overlay ? width - 208 : width - 8; canvasBottom = height - 36;
        inspectorX = overlay ? 8 : canvasRight + 8; inspectorWidth = overlay ? width - 16 : 192;
        int w = (width - (workspace==null?26:30)) / (workspace==null?6:8);
        String npcName = owner.graphNpc() == null ? "" : value(owner.graphNpc().getAsJsonObject("appearance"),"name",value(owner.graphNpc(), "id", ""));
        String ruleName = rule() == null ? tr("no_rules") : value(rule(), "id", "");
        toolbar(0, 20, w, tr("graph.npc", npcName), this::chooseNpc, true);
        toolbar(1, 20, w, tr("graph.rule", ruleName), this::chooseRule, rule() != null);
        toolbar(2, 20, w, tr("add_rule"), () -> {
            remember(); owner.graphDraft().addRule(owner.graphNpc());
            owner.graphSelect(owner.graphNpcIndex(), owner.graphNpc().getAsJsonArray("rules").size() - 1); switchGraph();
        }, editable()&&owner.graphNpc()!=null);
        toolbar(3, 20, w, tr("delete_rule"), () -> minecraft.setScreen(new ConfirmScreen(yes -> {
            if (yes) { remember(); ZombiesNpcSharedCanvas.delete(owner.graphDraft(), activeKey()); owner.graphSelect(owner.graphNpcIndex(), 0); switchGraph(); }
            minecraft.setScreen(this);
        }, Component.literal(tr("delete_rule")), Component.literal(ruleName))), editable() && rule() != null);
        toolbar(4, 20, w, owner.workspaceMode()?"保存战役工作区":tr("save"), this::saveGraph, editable());
        toolbar(5, 20, w, tr("graph.basic"), ()->{source="";owner.graphBack();}, true);
        if(workspace!=null){toolbar(6,20,w,"关卡："+workspace.section(scope).map(),this::chooseMap,true);toolbar(7,20,w,"＋ 战役 / 资源",()->workspace.menu(scope),true);}
        String[] types = {"ACTION", "BRANCH", "WAIT", "AWAIT", "INTERACT", "CHOICE", "END", "ENTRY"};
        int nodeWidth=(width-30)/8;
        for (int i = 0; i < types.length; i++) {
            String type = types[i];
            toolbar(i, 44, nodeWidth, tr(type.equals("ENTRY") ? "graph.entry_settings" : "graph.add." + type),
                    () -> { if (type.equals("ENTRY")) { remember(); owner.graphEdit(this, null); } else add(type); }, editable() && (!type.equals("ENTRY") || rule() != null));
        }
        int tw = (width - 30) / 8;
        toolbar(0, 68, tw, tr("graph.fit"), this::fit, !index.isEmpty()||workspace!=null);
        toolbar(1, 68, tw, tr("shared.focus"), this::focus, rule() != null);
        toolbar(2, 68, tw, tr("graph.layout"), () -> mutate(() -> { ZombiesNpcSharedCanvas.layout(owner.graphDraft()); fit(); }), editable() && !index.isEmpty());
        toolbar(3, 68, tw, tr("graph.unlink"), () -> mutate(this::unlinkSelected), editable() && node(selected) != null);
        toolbar(4, 68, tw, tr("graph.delete"), () -> mutate(this::deleteSelected), editable() && node(selected) != null && !value(node(selected), "type", "").equals("ENTRY"));
        toolbar(5, 68, tw, tr("graph.properties"), this::properties, node(selected) != null);
        undoButton = toolbar(6, 68, tw, tr("graph.undo"), () -> history(undo, redo), editable() && !undo.isEmpty());
        redoButton = toolbar(7, 68, tw, tr("graph.redo"), () -> history(redo, undo), editable() && !redo.isEmpty());
        buildInspector();
        if ((needsFit || previousWidth != width || previousHeight != height) && (!index.isEmpty()||workspace!=null)) { fit(); needsFit = false; }
        previousWidth = width; previousHeight = height;
    }
    private Button toolbar(int index, int y, int w, String text, Runnable click, boolean active) {
        return button(text, 8 + index * (w + 2), y, w, click, active);
    }
    private Button button(String text, int x, int y, int w, Runnable click, boolean active) {
        var b = addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(text, Math.max(8, w - 8))), ignored -> {
            try { click.run(); } catch (RuntimeException e) { message = detail(e); }
        }).bounds(x, y, w, 20).build()); b.active = active; b.setTooltip(Tooltip.create(Component.literal(text))); return b;
    }
    private void chooseNpc() {
        if(workspace!=null){workspace.chooseNpc(scope,i->{owner.graphSelect(i,0);switchGraph();});return;}
        var npcs = owner.graphDraft().npcs().asList().stream().map(JsonElement::getAsJsonObject).toList();
        var ids = npcs.stream().map(n -> value(n, "id", "")).toList();
        choose(tr("graph.choose_npc"), ids, value(owner.graphNpc(), "id", ""), Function.identity(), id -> {
            owner.graphSelect(ids.indexOf(id), 0); switchGraph();
        });
    }
    private void chooseRule() {
        var ids = owner.graphNpc().getAsJsonArray("rules").asList().stream().map(n -> value(n.getAsJsonObject(), "id", "")).toList();
        choose(tr("selected_rule"), ids, value(rule(), "id", ""), Function.identity(), id -> { owner.graphSelect(owner.graphNpcIndex(), ids.indexOf(id)); switchGraph(); });
    }
    private void choose(String title, List<String> options, String selected, Function<String, String> label, Consumer<String> change) {
        minecraft.setScreen(new ZombiesNpcChoiceScreen(this, title, options, selected, label, v -> {
            try { change.accept(v); } catch (RuntimeException e) { message = detail(e); refresh(); }
        }));
    }
    private void switchGraph() {
        selected = source = dragging = ""; inspectorScroll = 0; overlay = false; message = ""; refresh();
        if (rule() != null) { selected = activeKey() + "/" + value(ZombiesNpcSharedCanvas.find(owner.graphDraft(),activeKey()).entry(),"id",""); focus(); refresh(); }
    }
    private History state() { return new History(workspace==null?owner.graphDraft().snapshot():workspace.snapshot(), value(owner.graphNpc(),"id",""), rule() == null ? "" : value(rule(),"id",""), qualify(selected),scope); }
    private void remember() {
        var state = state(); if (undo.isEmpty() || !undo.peekLast().data().equals(state.data())) undo.addLast(state);
        while (undo.size() > 40) undo.removeFirst(); redo.clear();
        if (undoButton != null) undoButton.active = editable() && !undo.isEmpty();
        if (redoButton != null) redoButton.active = false;
    }
    private void mutate(Runnable change) { if (!editable()) return; remember(); change.run(); message = ""; refresh(); }
    private void history(Deque<History> from, Deque<History> to) {
        if (from.isEmpty()) return;
        selectedBadge=null;to.addLast(state()); var previous = from.removeLast(); if(workspace==null)owner.graphDraft().restoreWorking(previous.data());else{workspace.restore(previous.data());selectScope(previous.scope());}
        int ni=0,ri=0;
        for(int i=0;i<owner.graphDraft().npcs().size();i++) if(value(owner.graphDraft().npcs().get(i).getAsJsonObject(),"id","").equals(previous.npc()))ni=i;
        var rules=owner.graphDraft().npcs().isEmpty()?new JsonArray():owner.graphDraft().npcs().get(ni).getAsJsonObject().getAsJsonArray("rules");
        for(int i=0;i<rules.size();i++)if(value(rules.get(i).getAsJsonObject(),"id","").equals(previous.rule()))ri=i;
        owner.graphSelect(ni,ri); selected=previous.selected(); source=dragging=draggingGroup=""; refresh();
    }
    private void deleteSelected() { var n=node(selected); if(n!=null){if(mapEvent(n)){workspace.deleteMapEvent(contexts.get(n).scope(),n);selected="";return;}if(resource(n)){workspace.deleteResource(n);selected="";return;}activate(n);if(workspace!=null)workspace.removeNode(scope,contexts.get(n));ZombiesNpcGraphDraft.delete(flow(n)==null?ZombiesNpcSharedCanvas.looseRule(owner.graphDraft()):flow(n).rule(),value(n,"id",""));selected="";} }
    private void unlinkSelected() {
        var n=node(selected); if(n==null)return;
        for(String p:ports(n)){if(workspace!=null&&p.equals("item")){workspace.unlinkItem(contexts.get(n).scope(),contexts.get(n));continue;}if(workspace!=null)workspace.unlinkPort(contexts.get(n).scope(),contexts.get(n),p);if(!resource(n)&&!mapEvent(n)&&!p.equals("dependency")&&!p.equals("completed"))ZombiesNpcGraphDraft.target(n,p,"");}
        if(value(n,"type","").equals("END")&&flow(n)!=null)ZombiesNpcSharedCanvas.unlinkOutgoing(owner.graphDraft(),flow(n).key());
    }
    private void add(String type) {
        if (type.equals("ACTION")) {
            var kinds = Arrays.stream(ZombiesNpcConfig.Kind.values()).map(Enum::name).filter(k->!k.equals("CAMPAIGN"))
                    .toList();
            choose(tr("kind"), kinds, "DIALOGUE", k -> tr("kind." + k), kind -> {
                JsonObject action = new JsonObject(); var player = minecraft.player;
                var position = player == null ? new ZombiesNpcConfig.Position(0, 64, 0, 0) : new ZombiesNpcConfig.Position(player.getX(), player.getY(), player.getZ(), player.getYRot());
                ZombiesNpcEditorDraft.setKind(action, ZombiesNpcConfig.Kind.valueOf(kind), position); create(type, action);
            });
        } else create(type, null);
    }
    private void create(String type, JsonObject action) {
        mutate(() -> {
            double x = ((canvasRight - 8) / 2.0 - panX) / zoom, y = ((canvasBottom - 94) / 2.0 - panY) / zoom;
            if(workspace!=null){x-=workspace.offset(scope)[0];y-=workspace.offset(scope)[1];}
            var n = ZombiesNpcGraphDraft.add(ZombiesNpcSharedCanvas.looseRule(owner.graphDraft()), ZombiesNpcGraph.Type.valueOf(type), x, y, action);
            selected = prefix()+"_loose/" + value(n, "id", ""); inspectorScroll = testIndex = 0;
        });
    }
    private void properties() {
        if(selectedBadge!=null){workspace.editResource(selectedBadge);return;}
        var n = node(selected); if (n == null) return;
        if(mapEvent(n)){workspace.editMapEvent(contexts.get(n).scope(),value(n,"_mapEvent",""));return;}if(resource(n)){workspace.editResource(n);return;}activate(n);
        if (value(n, "type", "").equals("ACTION")) { remember(); owner.graphEdit(this, n.getAsJsonObject("action")); }
        else if (value(n, "type", "").equals("ENTRY")) { remember(); owner.graphEdit(this, null); }
        else if (width < 620) { overlay = !overlay; inspectorScroll = 0; refresh(); }
    }
    private void validate() { owner.graphDraft().validated(); message = ""; }

    private void buildInspector() {
        inspector.clear(); decorations.clear();
        if (width < 620 && !overlay) return;
        if(selectedBadge!=null&&workspace!=null){workspace.attachmentInspector(selectedBadge,(label,action)->rowButton(label,()->{action.run();selectedBadge=null;refresh();},editable()));returnDrawRows();return;}
        var n = node(selected);
        if (overlay) rowButton(tr("graph.canvas"), () -> { overlay = false; refresh(); }, true);
        if (n == null) { if(workspace!=null)rowButton("当前关卡设置",()->workspace.chapterSettings(scope),true);line(tr("graph.select_hint")); line(tr("graph.connect_hint")); returnDrawRows(); return; }
        if(mapEvent(n)){line("地图事件 · "+value(n,"name",""));line("独立于 NPC 的关卡流程");line("前置满足后，仍按事件的触发方式和波次执行");rowButton("编辑地图事件",this::properties,true);rowButton("本关全部地图事件",()->workspace.editMapEvent(contexts.get(n).scope(),""),true);returnDrawRows();return;}
        if(resource(n)){workspace.resourceInspector(n,(label,action)->rowButton(label,action,editable()));returnDrawRows();return;}
        activate(n);
        line(flow(n)==null?tr("loose.label"):value(flow(n).npc().getAsJsonObject("appearance"),"name",value(flow(n).npc(),"id",""))+" · "+value(flow(n).rule(),"id",""));
        line(tr("graph.type." + value(n, "type", "")) + " · " + value(n,"id",""));
        switch (value(n, "type", "")) {
            case "ENTRY" -> {
                select(tr("trigger"), List.of("INTERACT", "AUTO", "INITIAL"), value(rule(), "trigger", "INTERACT"), v -> tr("trigger." + v), v -> {
                    if (v.equals("AUTO") && ZombiesNpcGraphDraft.usesActor(rule())) { message = tr("graph.error.actor"); return; }
                    mutate(() -> owner.graphDraft().setTrigger(owner.graphNpc(),rule(),v));
                });
                if(value(rule(),"trigger","").equals("INITIAL")){
                    if(!ZombiesNpcGraphDraft.initializedEntry(n)){rowButton("在入口设置判断与初始状态",()->mutate(()->ZombiesNpcGraphDraft.initializeEntry(rule())),editable());line("原初始化链保留；可将判断和状态设置到入口。");}
                    else{initializationInspector(n);field(tr("action_interval"),rule(),"actionIntervalSeconds","1");break;}
                }
                field(tr("action_interval"), rule(), "actionIntervalSeconds", "1");
                field(tr("min_wave"),rule(),"minWave","0");
                line("屏障入口门槛："+rule().getAsJsonArray("openedBarriers").toString());
                line("物品入口门槛："+value(rule(),"requiredItem",""));
                rowButton("清除波次／屏障／物品入口门槛",()->mutate(()->{rule().addProperty("minWave",0);rule().add("openedBarriers",new JsonArray());rule().addProperty("requiredItem","");}),editable());
                rowButton(tr("graph.entry_settings"), () -> { remember(); owner.graphEdit(this, null); }, editable());
                line(tr("shared.dependencies"));
                for (var requirement : rule().getAsJsonArray("requires")) {
                    String predecessor=requirement.getAsString();
                    rowButton(tr("shared.remove_dependency",predecessor), () -> mutate(() -> ZombiesNpcSharedCanvas.unlink(owner.graphDraft(),predecessor,activeKey())), editable());
                }
            }
            case "ACTION" -> {
                actionInspector(n.getAsJsonObject("action"));
                rowButton(tr("graph.edit_action"), this::properties, true);
            }
            case "INTERACT" -> {line(tr("interaction.help"));line(tr("interaction.help2"));}
            case "CHOICE" -> choiceInspector(n);
            case "WAIT" -> field(tr("graph.seconds"), n, "seconds", "1");
            case "BRANCH", "AWAIT" -> conditionInspector(n.getAsJsonObject("condition"));
            case "END" -> rowButton(tr(Boolean.parseBoolean(value(n,"complete","true"))?"end.complete":"end.retry"), () -> mutate(() -> {
                boolean next=!Boolean.parseBoolean(value(n,"complete","true"));
                if(!next && flow(n)!=null && value(rule(),"trigger","INTERACT").equals("AUTO"))throw new IllegalArgumentException(tr("end.auto"));
                n.addProperty("complete",next);
            }),editable());
        }
        if(value(n,"type","").equals("END"))line(tr("shared.link_hint"));
        for (String p : nativePorts(n)) {
            line(portLabel(n,p) + " → " + ZombiesNpcGraphDraft.target(n,p));
        }
        if(workspace!=null){rowButton("当前关卡设置",()->workspace.chapterSettings(scope),true);workspace.nodeInspector(scope,flow(n),n,(label,action)->rowButton(label,action,editable()));}
        returnDrawRows();
    }
    private void initializationInspector(JsonObject n){
        line("先判断并设置初始状态，再生成 NPC，随后执行所接动作。");
        var settings=n.getAsJsonObject("initialization");
        for(String key:List.of("whenTrue","whenFalse")){var patch=settings.getAsJsonObject(key);String state=!patch.has("present")?"沿用配置与历史状态":!patch.get("present").getAsBoolean()?"不出现":patch.has("alive")&&!patch.get("alive").getAsBoolean()?"出现并死亡":"出现并存活";String label=key.equals("whenTrue")?"满足时":"不满足时";rowButton(label+"："+state,()->choose(label+"的 NPC 初始状态",List.of("inherit","hidden","alive","dead"),"inherit",v->switch(v){case "hidden"->"不出现（没有实体）";case "alive"->"出现并存活";case "dead"->"出现并倒地死亡";default->"沿用本关配置与人物历史";},v->mutate(()->{var result=new JsonObject();if(!v.equals("inherit")){result.addProperty("present",!v.equals("hidden"));if(!v.equals("hidden"))result.addProperty("alive",v.equals("alive"));}settings.add(key,result);})),editable());}
        rowButton(n.has("condition")?"取消入口条件（始终走满足）":"＋ 设置入口判断条件",()->mutate(()->{if(n.has("condition"))n.remove("condition");else{var condition=new JsonObject();condition.addProperty("match","ALL");var tests=new JsonArray();var t=ZombiesNpcGraphDraft.test();t.addProperty("kind","NPC_STATE");t.addProperty("item","alive");t.addProperty("reference","");tests.add(t);condition.add("tests",tests);n.add("condition",condition);}}),editable());
        line("两种出口都可接聊天、等待或地图动作；未连接则结束。");
        if(n.has("condition"))conditionInspector(n.getAsJsonObject("condition"));
    }
    private void choiceInspector(JsonObject n) {
        boolean vote=Boolean.parseBoolean(value(n,"teamVote","false"));
        rowButton(vote?"重要选择：全队投票":"普通选择：当前玩家",()->mutate(()->n.addProperty("teamVote",!vote)),editable());
        if(!n.has("segments"))n.add("segments",new JsonArray());
        var segments=n.getAsJsonArray("segments");
        int stage=conversationStages.getOrDefault(selected,-1);
        if(stage>=segments.size())stage=-1;
        var pages=new ArrayList<String>();for(int i=0;i<segments.size();i++)pages.add(Integer.toString(i));pages.add("final");
        select(tr("conversation.stage"),pages,stage<0?"final":Integer.toString(stage),v->v.equals("final")?tr("conversation.final",segments.size()+1):tr("conversation.stage_number",Integer.parseInt(v)+1),v->{conversationStages.put(selected,v.equals("final")?-1:Integer.parseInt(v));inspectorScroll=0;refresh();});
        rowButton(tr("conversation.add_stage"),()->mutate(()->{var part=new JsonObject();part.addProperty("text",tr("conversation.new_text"));part.addProperty("reply",tr("conversation.new_reply"));segments.add(part);conversationStages.put(selected,segments.size()-1);inspectorScroll=0;}),editable()&&segments.size()<31);
        if(stage>=0){segmentInspector(n,segments,stage);return;}
        List<String> speakers=new ArrayList<>(List.of(""));
        for(var npc:owner.graphDraft().npcs())speakers.add(value(npc.getAsJsonObject(),"id",""));
        select(tr("conversation.speaker"),speakers,value(n,"speaker",""),v->v.isBlank()?tr("self"):v,v->mutate(()->n.addProperty("speaker",v)));
        var textLines=new ArrayList<>(Arrays.asList(value(n,"text","").split("\\n",-1)));
        for(int i=0;i<textLines.size();i++){
            int j=i;line(tr("dialogue")+" "+(i+1));
            inspector.add(y->{var box=addRenderableWidget(new EditBox(font,inspectorX+6,y,inspectorWidth-12,20,Component.literal(tr("dialogue"))));
                box.setMaxLength(8192);box.setValue(textLines.get(j));box.setEditable(editable());
                box.setResponder(v->{remember();textLines.set(j,v);n.addProperty("text",String.join("\n",textLines));});});
            rowButton(tr("conversation.remove_line",i+1),()->mutate(()->{textLines.remove(j);n.addProperty("text",String.join("\n",textLines));}),editable()&&textLines.size()>1);
        }
        rowButton(tr("add_line"),()->mutate(()->n.addProperty("text",value(n,"text","")+"\n")),editable());
        rowButton(tr("conversation.preview"),()->previewConversation(n,0),true);
        var options=n.getAsJsonArray("options");
        for(int i=0;i<options.size();i++)line((i+1)+". "+value(options.get(i).getAsJsonObject(),"text",""));
        for(int i=0;i<options.size();i++){
            final int j=i;var o=options.get(i).getAsJsonObject();
            field(tr("conversation.option",i+1),o,"text","");
            line(tr("conversation.route")+" → "+value(o,"next",""));
            boolean close=Boolean.parseBoolean(value(o,"closeOnSelect","false"));
            rowButton(tr(close?"conversation.close_wait":"conversation.continue"),()->mutate(()->o.addProperty("closeOnSelect",!close)),editable());
            boolean gated=o.has("condition")&&!o.get("condition").isJsonNull();
            rowButton(tr(gated?"conversation.conditional":"conversation.always"),()->mutate(()->{
                if(gated)o.remove("condition");else {var c=new JsonObject();c.addProperty("match","ALL");var tests=new JsonArray();tests.add(ZombiesNpcGraphDraft.test());c.add("tests",tests);o.add("condition",c);}
            }),editable());
            if(gated)conditionInspector(o.getAsJsonObject("condition"));
            rowButton(tr("conversation.remove",i+1),()->mutate(()->options.remove(j)),editable()&&options.size()>1);
        }
        rowButton(tr("conversation.add"),()->mutate(()->{
            int i=1;while(true){String id="choice_"+i;if(options.asList().stream().noneMatch(e->value(e.getAsJsonObject(),"id","").equals(id)))break;i++;}
            options.add(ZombiesNpcGraphDraft.option(i));
        }),editable()&&options.size()<12);
    }
    private void segmentInspector(JsonObject node,JsonArray segments,int index){
        var part=segments.get(index).getAsJsonObject();var speakers=new ArrayList<String>(List.of(""));for(var npc:owner.graphDraft().npcs())speakers.add(value(npc.getAsJsonObject(),"id",""));
        select(tr("conversation.speaker"),speakers,value(part,"speaker",""),v->v.isBlank()?tr("self"):v,v->mutate(()->part.addProperty("speaker",v)));
        field(tr("dialogue"),part,"text","");field(tr("conversation.reply"),part,"reply","");
        rowButton(tr("conversation.stage_up"),()->mutate(()->{var other=segments.get(index-1);segments.set(index-1,part);segments.set(index,other);conversationStages.put(selected,index-1);}),editable()&&index>0);
        rowButton(tr("conversation.stage_down"),()->mutate(()->{var other=segments.get(index+1);segments.set(index+1,part);segments.set(index,other);conversationStages.put(selected,index+1);}),editable()&&index<segments.size()-1);
        rowButton(tr("conversation.stage_delete"),()->mutate(()->{segments.remove(index);conversationStages.put(selected,-1);}),editable());
        rowButton(tr("conversation.preview"),()->previewConversation(node,index),true);
        line(tr("conversation.stage_hint"));
    }
    private void previewConversation(JsonObject node,int stage){
        var segments=node.getAsJsonArray("segments");boolean prefix=stage<segments.size();var part=prefix?segments.get(stage).getAsJsonObject():node;
        var answers=prefix?List.of(new ZombiesNpcDialogueNetwork.Answer("next",value(part,"reply",tr("conversation.new_reply")))):node.getAsJsonArray("options").asList().stream().map(JsonElement::getAsJsonObject).map(o->new ZombiesNpcDialogueNetwork.Answer(value(o,"id",""),value(o,"text",""))).toList();
        minecraft.setScreen(new com.cdp.codpattern.client.gui.screen.zombies.ZombiesNpcDialogueScreen(new ZombiesNpcDialogueNetwork.View(UUID.randomUUID(),true,-1,Component.literal(tr("conversation.preview_name")),Component.literal(value(part,"text","")),answers),answer->{if(prefix&&!answer.isEmpty())previewConversation(node,stage+1);else minecraft.setScreen(this);}));
    }
    private List<JsonObject> nodeTags(JsonObject n){return workspace==null||resource(n)||contexts.get(n)==null||flow(n)==null||workspace.section(contexts.get(n).scope())==null||workspace.section(contexts.get(n).scope()).chapter().isBlank()?List.of():workspace.badges(workspace.nodeEndpoint(contexts.get(n).scope(),flow(n),n));}
    private int nodeHeight(JsonObject n){if(resource(n))return 48;if(mapEvent(n))return 88;int base=itemSocket(n)?116:value(n,"type","").equals("CHOICE")?Math.max(NH,61+n.getAsJsonArray("options").size()*22):NH;if(dependencyOutput(n))base=Math.max(base,itemOutput(n)?136:100);return base+16*nodeTags(n).size();}
    private int badgeY(JsonObject n,int index){return nodeHeight(n)-16-16*(nodeTags(n).size()-index);}
    private JsonObject badgeAt(double x,double y){for(var n:nodeList()){var badges=nodeTags(n);for(int i=0;i<badges.size();i++)if(resource(badges.get(i))&&x>=sx(n)+5*zoom&&x<=sx(n)+(NW-5)*zoom&&y>=sy(n)+badgeY(n,i)*zoom&&y<=sy(n)+(badgeY(n,i)+14)*zoom)return badges.get(i);}return null;}
    private int portOffset(JsonObject n,String p){if(p.equals("dependency"))return mapEvent(n)?68:itemOutput(n)?112:68;if(p.equals("item"))return 92;return p.startsWith("option:")?43+ZombiesNpcGraphDraft.ports(n).indexOf(p)*22:p.equals("onFalse")?68:43;}
    private String portLabel(JsonObject n,String p){return p.equals("dependency")?"完成前置":p.equals("item")?"道具引用":p.equals("reference")?"引用":p.startsWith("option:")?font.plainSubstrByWidth(value(ZombiesNpcGraphDraft.portObject(n,p),"text",""),NW-54):tr(p.equals("completed")?"shared.completed":p.equals("onFalse")?"graph.false":(value(n,"type","").equals("BRANCH")||ZombiesNpcGraphDraft.initializedEntry(n))?"graph.true":"graph.next");}
    private void conditionInspector(JsonObject c) {
        select(tr("graph.match"), List.of("ALL", "ANY"), value(c, "match", "ALL"), v -> tr("graph.match." + v), v -> mutate(() -> c.addProperty("match", v)));
        var tests = c.getAsJsonArray("tests");
        for(int i=0;i<tests.size();i++) line((i+1)+". "+testSummary(tests.get(i).getAsJsonObject()));
        for(int i=0;i<tests.size();i++) {
        final int index=i; line(tr("list.condition",i+1));
        var t = tests.get(i).getAsJsonObject();
        List<String> types=new ArrayList<>(Arrays.stream(ZombiesNpcGraph.TestKind.values()).map(Enum::name).filter(k->!editingInitial()||List.of("NPC_STATE","NPC_ALIVE","CAMPAIGN_STATE").contains(k)).filter(k -> (!k.equals("ITEM_ACTOR")&&!k.equals("CAMPAIGN_ITEM")) || !editingAutomatic()).toList());
        if(!editingAutomatic()&&!editingInitial())types.add("ITEM_ACTOR_MISSING");
        String selectedType=value(t,"kind","WAVE");
        if(selectedType.equals("ITEM_ACTOR") && Boolean.parseBoolean(value(t,"negated","false")))selectedType="ITEM_ACTOR_MISSING";
        select(tr("graph.test_kind"),types,selectedType,v -> tr("graph.test."+v),v -> mutate(() -> {
            t.addProperty("kind",v.equals("ITEM_ACTOR_MISSING")?"ITEM_ACTOR":v); t.addProperty("negated",v.equals("ITEM_ACTOR_MISSING"));if(v.equals("NPC_STATE"))t.addProperty("item","alive");if(v.equals("CAMPAIGN_STATE"))t.addProperty("item","true");if(List.of("NPC_STATE","NPC_ALIVE","CAMPAIGN_STATE","RULE_DONE","CAMPAIGN_ITEM").contains(v))t.addProperty("reference","");
        }));
        if(!value(t,"kind","").equals("ITEM_ACTOR"))rowButton(tr("graph.negate")+": "+tr("bool."+value(t,"negated","false")),()->mutate(()->t.addProperty("negated",!Boolean.parseBoolean(value(t,"negated","false")))),editable());
        switch (value(t, "kind", "WAVE")) {
            case "NPC_STATE"->{var refs=new ArrayList<String>();for(var e:owner.graphDraft().npcs())refs.add(value(e.getAsJsonObject(),"id",""));if(workspace!=null)refs.addAll(workspace.actorReferences());select("检查人物",refs,value(t,"reference",""),id->id.startsWith("actor:")?workspace.actorName(id):"本关 · "+id,v->mutate(()->t.addProperty("reference",v)));select("状态",List.of("alive","dead","hidden"),value(t,"item","alive"),id->id.equals("alive")?"存活":id.equals("dead")?"死亡（倒地）":"不出现",v->mutate(()->t.addProperty("item",v)));line("跨关请选已保存人物；未记录过的状态不视为死亡。");}
            case "CAMPAIGN_STATE"->{if(workspace!=null)select("检查重要节点",workspace.stateIds(),value(t,"reference",""),workspace::stateLabel,v->mutate(()->t.addProperty("reference",v)));else field("重要节点内部编号",t,"reference","");field("需要等于的状态值",t,"item","true");}
            case "CAMPAIGN_ITEM"->{if(workspace!=null&&value(t,"reference","").startsWith("item:"))line("剧情道具：由道具接口绑定");else field("剧情物品内部编号",t,"reference","");field(tr("count"),t,"count","1");}
            case "WAVE" -> field(tr("min_wave"), t, "value", "1");
            case "BARRIER" -> select(tr("barrier_group"), owner.graphBarriers().stream().map(String::valueOf).toList(), value(t, "value", "1"), Function.identity(), v -> mutate(() -> t.addProperty("value", Integer.parseInt(v))));
            case "ITEM_ROOM", "ITEM_ACTOR" -> {
                field(tr("item"), t, "item", "minecraft:emerald"); field(tr("count"), t, "count", "1");
                rowButton(tr("inventory_picker"), () -> {
                    if (minecraft.player == null) return;
                    List<ZombiesNpcStackPickerScreen.Entry> entries = new ArrayList<>();
                    var inventory = minecraft.player.getInventory();
                    for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                        var stack = inventory.getItem(slot);
                        if (!stack.isEmpty()) entries.add(new ZombiesNpcStackPickerScreen.Entry(stack.copy(), stack.save(new net.minecraft.nbt.CompoundTag()).toString(), stack.getHoverName().getString(), stack.getCount()));
                    }
                    minecraft.setScreen(new ZombiesNpcStackPickerScreen(this, tr("inventory_picker"), entries, e -> mutate(() -> { t.addProperty("item", e.value()); t.addProperty("count", e.count()); })));
                }, editable());
            }
            case "RULE_DONE", "NPC_ALIVE" -> {
                List<String> references = new ArrayList<>();
                for (var element : owner.graphDraft().npcs()) {
                    var npc = element.getAsJsonObject(); String id = value(npc, "id", "");
                    if (value(t, "kind", "").equals("NPC_ALIVE")) references.add(id);
                    else for (var r : npc.getAsJsonArray("rules")) references.add(id + "." + value(r.getAsJsonObject(), "id", ""));
                }
                select(tr("target"), references, value(t, "reference", ""), Function.identity(), v -> mutate(() -> t.addProperty("reference", v)));
            }
        }
        rowButton(tr("list.remove_condition",i+1), () -> mutate(() -> tests.remove(index)), editable() && tests.size()>1);
        }
        rowButton(tr("graph.add_test"), () -> mutate(() -> tests.add(ZombiesNpcGraphDraft.test())), editable() && tests.size()<16);
    }
    private String testSummary(JsonObject t) {
        String kind=value(t,"kind","WAVE");boolean negated=Boolean.parseBoolean(value(t,"negated","false"));
        String name=tr("graph.test."+(kind.equals("ITEM_ACTOR")&&negated?"ITEM_ACTOR_MISSING":kind));
        if(negated&&!kind.equals("ITEM_ACTOR"))name=tr("list.not")+name;
        return name+switch(kind){case "ITEM_ROOM","ITEM_ACTOR" -> " · "+value(t,"item","")+" × "+value(t,"count","1");case "WAVE","BARRIER" -> " · "+value(t,"value","1");default -> " · "+value(t,"reference","");};
    }
    private void actionInspector(JsonObject a) {
        var kinds = Arrays.stream(ZombiesNpcConfig.Kind.values()).map(Enum::name).filter(k->!k.equals("CAMPAIGN")).filter(k->!editingInitial()||k.equals("NPC"))
                .filter(k -> !editingAutomatic() || !List.of("GIVE_ITEM", "TAKE_ITEM").contains(k)).toList();
        select(tr("kind"), kinds, value(a, "kind", "DIALOGUE"), v -> tr("kind." + v), v -> mutate(() -> {
            var p = minecraft.player;
            var pos = p == null ? new ZombiesNpcConfig.Position(0,64,0,0) : new ZombiesNpcConfig.Position(p.getX(),p.getY(),p.getZ(),p.getYRot());
            ZombiesNpcEditorDraft.setKind(a, ZombiesNpcConfig.Kind.valueOf(v), pos);
        }));
        if(List.of("NPC","DIALOGUE").contains(value(a,"kind","DIALOGUE"))) {
            List<String> targets=new ArrayList<>(List.of(""));
            for(var n:owner.graphDraft().npcs())targets.add(value(n.getAsJsonObject(),"id",""));
            select(tr("target"),targets,value(a,"target",""),v -> v.isBlank()?tr("self"):v,v -> mutate(() -> {if(v.isBlank())a.remove("target");else a.addProperty("target",v);}));
        }
        switch (value(a, "kind", "DIALOGUE")) {
            case "CAMPAIGN"->{if(workspace==null)field("战役事件内部编号",a,"text","");else select("战役事件",workspace.eventIds(scope),value(a,"text",""),workspace::eventName,v->mutate(()->a.addProperty("text",v)));}
            case "DIALOGUE" -> {
                List<String> lines = new ArrayList<>(Arrays.asList(value(a, "text", "").split("\\n", -1)));
                for (int i = 0; i < lines.size(); i++) {
                    int index = i; line(tr("dialogue") + " " + (i + 1));
                    inspector.add(y -> {
                        var box = addRenderableWidget(new EditBox(font, inspectorX + 6, y, inspectorWidth - 12, 20, Component.literal(tr("dialogue"))));
                        box.setMaxLength(32767); box.setValue(lines.get(index)); box.setEditable(editable());
                        box.setResponder(v -> { remember(); lines.set(index, v); a.addProperty("text", String.join("\n", lines)); message = ""; });
                    });
                }
                rowButton(tr("add_line"), () -> mutate(() -> a.addProperty("text", value(a,"text","") + "\n")), editable());
            }
            case "TAKE_ITEM", "GIVE_ITEM" -> { field(tr("item"), a, "item", "minecraft:emerald"); field(tr("count"), a, "count", "1"); }
            case "NPC" -> rowButton("设置出现 / 生死状态",()->choose("NPC 状态",List.of("keep","hidden","alive","dead"),"keep",v->switch(v){case "hidden"->"不出现（无实体）";case "alive"->"出现并存活";case "dead"->"出现并倒地死亡";default->"保留当前出现与生死状态";},v->mutate(()->{if(!a.has("appearance"))a.add("appearance",new JsonObject());var patch=a.getAsJsonObject("appearance");if(v.equals("keep")){patch.remove("present");patch.remove("alive");}else{patch.addProperty("present",!v.equals("hidden"));if(!v.equals("hidden"))patch.addProperty("alive",v.equals("alive"));}})),editable());
            case "MAP_EVENT" -> select(tr("map_event"),owner.graphEvents(),value(a,"text",""),Function.identity(),v->mutate(()->a.addProperty("text",v)));
            case "OPEN_BARRIER" -> select(tr("barrier_group"), owner.graphBarriers().stream().map(String::valueOf).toList(), value(a,"barrierGroup","1"), Function.identity(), v -> mutate(() -> a.addProperty("barrierGroup", Integer.parseInt(v))));
            default -> line(tr("graph.full_properties"));
        }
    }
    private void line(String text) { inspector.add(y -> decorations.add(() -> graphics.drawString(font, font.plainSubstrByWidth(text, inspectorWidth - 12), inspectorX + 6, y + 6, 0xFFBFCED7, false))); }
    private void rowButton(String text, Runnable click, boolean active) { inspector.add(y -> button(text, inspectorX + 6, y, inspectorWidth - 12, click, active)); }
    private void field(String label, JsonObject obj, String key, String fallback) {
        line(label);
        inspector.add(y -> {
            var box = addRenderableWidget(new EditBox(font, inspectorX + 6, y, inspectorWidth - 12, 20, Component.literal(label)));
            box.setMaxLength(32767); box.setValue(value(obj, key, fallback)); box.setEditable(editable());
            box.setResponder(v -> { remember(); obj.addProperty(key, v);if(workspace!=null&&node(selected)!=null)workspace.syncCount(scope,flow(node(selected)),node(selected),obj,key,v); message = ""; });
        });
    }
    private void select(String label, List<String> options, String selected, Function<String, String> caption, Consumer<String> change) {
        line(label); rowButton(selected.isBlank() ? tr("graph.choose") : caption.apply(selected) + " ▾", () -> choose(label, options, selected, caption, change), editable() && !options.isEmpty());
    }
    private void returnDrawRows() {
        int count = Math.max(1, (canvasBottom - 100) / 24);
        inspectorScroll = Math.max(0, Math.min(inspectorScroll, inspector.size() - count));
        for (int i = inspectorScroll; i < Math.min(inspector.size(), inspectorScroll + count); i++) inspector.get(i).accept(100 + (i - inspectorScroll) * 24);
    }

    private double sx(JsonObject n) { return 8 + panX + px(n) * zoom; }
    private double sy(JsonObject n) { return 94 + panY + py(n) * zoom; }
    private double outputY(JsonObject n, String p) { return sy(n) + portOffset(n,p) * zoom; }
    private double inputY(JsonObject n) { return sy(n)+(resource(node(source))&&itemInput(n)?92:(port.equals("dependency")||port.equals("completed"))&&Set.of("ENTRY","BRANCH","AWAIT").contains(value(n,"type",""))?68:43)*zoom; }
    private boolean inCanvas(double x, double y) { return !overlay && x >= 8 && x < canvasRight && y >= 94 && y < canvasBottom; }
    private boolean near(double x, double y, double a, double b) { return Math.abs(x - a) < 8 && Math.abs(y - b) < 8; }
    private JsonObject inputAt(double x,double y) {
        JsonObject best=null;double distance=129;
        for(var n:nodeList()){double d=Math.pow(x-sx(n),2)+Math.pow(y-inputY(n),2);if(near(x,y,sx(n),inputY(n))&&d<distance){best=n;distance=d;}}
        return best;
    }
    private record Output(JsonObject node,String port) { }
    private Output outputAt(double x,double y) {
        Output best=null;double distance=129;
        for(var n:nodeList())for(String p:ports(n)){
            double d=Math.pow(x-sx(n)-NW*zoom,2)+Math.pow(y-outputY(n,p),2);
            if(near(x,y,sx(n)+NW*zoom,outputY(n,p))&&d<distance){best=new Output(n,p);distance=d;}
        }
        return best;
    }
    private void wire(JsonObject target) {
        var from=node(source);if(target==null||from==null)return;
        try{mutate(()->{
            if(workspace!=null&&workspace.connect(contexts.get(from).scope(),contexts.get(from),port,contexts.get(target).scope(),contexts.get(target))){selected=key(target);return;}
            activate(from);
            if(port.equals("completed")){
                if(flow(from)==null)throw new IllegalArgumentException(tr("loose.attach_first"));
                if(value(target,"type","").equals("ENTRY"))ZombiesNpcSharedCanvas.connect(owner.graphDraft(),flow(from).key(),flow(target).key());
                else ZombiesNpcSharedCanvas.connectCondition(flow(from).key(),target);
            }else{
                var result=ZombiesNpcSharedCanvas.connectExecution(owner.graphDraft(),contexts.get(from),port,contexts.get(target));
                selected=prefix()+ZombiesNpcSharedCanvas.localKey(result.key());if(result.flow()!=null)owner.graphSelect(result.flow().npcIndex(),result.flow().ruleIndex());
            }
        });}catch(RuntimeException e){message=detail(e);}source="";
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(super.mouseClicked(x,y,button))return true;if(!inCanvas(x,y))return false;
        lastX=x;lastY=y;
        if(button==0){var badge=badgeAt(x,y);if(badge!=null){selectedBadge=badge;selected="";inspectorScroll=0;if(width<620)overlay=true;refresh();return true;}selectedBadge=null;}
        if(button==1){
            if(workspace!=null)for(var section:workspace.sections()){var b=mapBounds(section.scope());double gx=8+panX+b[0]*zoom,gy=94+panY+b[1]*zoom;if(x>=gx&&x<=8+panX+b[2]*zoom&&y>=gy&&y<=gy+24*zoom){selectScope(section.scope());workspace.chapterSettings(scope);return true;}}
            source="";var output=outputAt(x,y);
            if(output!=null){mutate(()->{if(workspace!=null&&output.port().equals("item")){workspace.unlinkItem(contexts.get(output.node()).scope(),contexts.get(output.node()));return;}if(workspace!=null)workspace.unlinkPort(contexts.get(output.node()).scope(),contexts.get(output.node()),output.port());if(resource(output.node())||mapEvent(output.node())||output.port().equals("dependency"))return;activate(output.node());if(output.port().equals("completed"))ZombiesNpcSharedCanvas.unlinkOutgoing(owner.graphDraft(),flow(output.node()).key());else ZombiesNpcGraphDraft.target(output.node(),output.port(),"");});return true;}
            if(workspace!=null)for(var n:nodeList())if(itemInput(n)&&near(x,y,sx(n),sy(n)+92*zoom)){mutate(()->workspace.unlinkItem(contexts.get(n).scope(),contexts.get(n)));return true;}
            var input=inputAt(x,y);if(input!=null&&value(input,"type","").equals("ENTRY"))mutate(()->flow(input).rule().add("requires",new JsonArray()));
            return true;
        }
        if(button==2){panning=true;return true;}if(button!=0)return false;
        if(!source.isBlank()){var target=inputAt(x,y);if(target!=null){wire(target);return true;}}
        var output=outputAt(x,y);if(output!=null&&editable()){source=key(output.node());port=output.port();return true;}
        var all=nodeList();
        for(int i=all.size()-1;i>=0;i--){var n=all.get(i);if(x>=sx(n)&&x<=sx(n)+NW*zoom&&y>=sy(n)&&y<=sy(n)+nodeHeight(n)*zoom){
            String id=key(n);long now=System.currentTimeMillis();boolean twice=qualify(selected).equals(id)&&now-lastClick<300;lastClick=now;
            activate(n);selected=id;inspectorScroll=testIndex=0;
            if(twice){properties();return true;}if(editable()){remember();dragging=id;}refresh();return true;
        }}
        for(var f:flows){var b=bounds(f);double gx=8+panX+(b[0]-12)*zoom,gy=94+panY+(b[1]-30)*zoom;
            if(x>=gx&&x<=8+panX+(b[2]+12)*zoom&&y>=gy&&y<=gy+24*zoom){
                selectScope(f.scope());owner.graphSelect(f.npcIndex(),f.ruleIndex());selected=f.key()+"/"+value(f.entry(),"id","");
                if(editable()){remember();draggingGroup=f.key();}inspectorScroll=0;refresh();return true;
            }
        }
        if(workspace!=null)for(var section:workspace.sections()){var b=mapBounds(section.scope());double gx=8+panX+b[0]*zoom,gy=94+panY+b[1]*zoom;if(x>=gx&&x<=8+panX+b[2]*zoom&&y>=gy&&y<=gy+24*zoom){selectScope(section.scope());if(editable()){remember();draggingMap=scope;}refresh();return true;}}
        panning=true;return true;
    }
    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (panning) { panX += x - lastX; panY += y - lastY; lastX = x; lastY = y; return true; }
        if(!draggingMap.isBlank()){workspace.moveSection(draggingMap,(x-lastX)/zoom,(y-lastY)/zoom);lastX=x;lastY=y;return true;}
        if(!draggingGroup.isBlank()) {
            var f=flows.stream().filter(v->v.key().equals(draggingGroup)).findFirst().orElse(null);
            if(f!=null)try{ZombiesNpcSharedCanvas.translate(f,(x-lastX)/zoom,(y-lastY)/zoom);}catch(IllegalArgumentException e){message=e.getMessage();}
            lastX=x;lastY=y;return true;
        }
        var n = node(dragging);
        if (n != null) {
            n.addProperty("x", Math.max(-99900, Math.min(99900, number(n, "x") + (x - lastX) / zoom)));
            n.addProperty("y", Math.max(-99900, Math.min(99900, number(n, "y") + (y - lastY) / zoom)));
            if(resource(n))workspace.moveResource(n,number(n,"x"),number(n,"y"));if(mapEvent(n))workspace.moveMapEvent(n);
            lastX = x; lastY = y; return true;
        }
        return !source.isBlank() || super.mouseDragged(x, y, button, dx, dy);
    }
    @Override public boolean mouseReleased(double x, double y, int button) {
        var dropped=node(dragging);
        if(button==0&&workspace!=null&&resource(dropped)&&workspace.resourceKind(dropped).equals("state")){for(var target:nodeList())if(!resource(target)&&flow(target)!=null&&x>=sx(target)&&x<=sx(target)+NW*zoom&&y>=sy(target)&&y<=sy(target)+nodeHeight(target)*zoom){panning=false;dragging=draggingGroup=draggingMap="";try{workspace.attachResource(dropped,contexts.get(target).scope(),flow(target),target);}catch(RuntimeException e){message=detail(e);}return true;}}
        panning = false; dragging = draggingGroup = draggingMap = "";
        if (button == 0 && !source.isBlank() && inCanvas(x, y)) { var target = inputAt(x, y); if (target != null) { wire(target); return true; } }
        return super.mouseReleased(x, y, button);
    }
    @Override public boolean mouseScrolled(double x, double y, double delta) {
        if (overlay || x >= inspectorX && width >= 620) { inspectorScroll += delta > 0 ? -1 : 1; refresh(); return true; }
        if (inCanvas(x, y)) {
            double next = Math.max(.03, Math.min(1.5, zoom * Math.pow(1.15, delta)));
            panX = (x - 8) - (x - 8 - panX) * next / zoom;
            panY = (y - 94) - (y - 94 - panY) * next / zoom; zoom = next; return true;
        }
        return false;
    }
    private double[] bounds(ZombiesNpcSharedCanvas.Flow flow){
        var all=flow.nodes();return new double[]{all.stream().mapToDouble(n->px(n)).min().orElse(0),all.stream().mapToDouble(n->py(n)).min().orElse(0),all.stream().mapToDouble(n->px(n)+NW).max().orElse(NW),all.stream().mapToDouble(n->py(n)+nodeHeight(n)).max().orElse(NH)};
    }
    private void fit(){if(workspace==null){fitNodes(nodeList());return;}var bounds=new ArrayList<double[]>();for(var section:workspace.sections())bounds.add(mapBounds(section.scope()));for(var n:nodeList())if(resource(n))bounds.add(new double[]{px(n)-16,py(n)-16,px(n)+NW+16,py(n)+nodeHeight(n)+16});if(bounds.isEmpty())return;fitBounds(bounds.stream().mapToDouble(b->b[0]).min().orElse(0),bounds.stream().mapToDouble(b->b[1]).min().orElse(0),bounds.stream().mapToDouble(b->b[2]).max().orElse(NW),bounds.stream().mapToDouble(b->b[3]).max().orElse(NH));}
    private void focus(){var f=flows.stream().filter(v->v.key().equals(activeKey())).findFirst().orElse(null);if(f!=null)fitNodes(f.nodes());}
    private void fitNodes(List<JsonObject> all){
        if(all.isEmpty())return;
        double minX=all.stream().mapToDouble(n->px(n)-16).min().orElse(0),minY=all.stream().mapToDouble(n->py(n)-34).min().orElse(0);
        double maxX=all.stream().mapToDouble(n->px(n)+NW+16).max().orElse(NW),maxY=all.stream().mapToDouble(n->py(n)+nodeHeight(n)+16).max().orElse(NH);
        fitBounds(minX,minY,maxX,maxY);
    }
    private void fitBounds(double minX,double minY,double maxX,double maxY){
        zoom=Math.max(.03,Math.min(1,Math.min((canvasRight-32)/(maxX-minX),(canvasBottom-118)/(maxY-minY))));
        panX=(canvasRight-8-(maxX-minX)*zoom)/2-minX*zoom;panY=(canvasBottom-94-(maxY-minY)*zoom)/2-minY*zoom;
    }
    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (hasControlDown() && key == GLFW.GLFW_KEY_S) { saveGraph(); return true; }
        if (getFocused() instanceof EditBox && key != GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(key, scan, mods);
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (!source.isBlank()) source = ""; else if (overlay) { overlay = false; refresh(); } else onClose(); return true;
        }
        boolean control=hasControlDown()||(mods&GLFW.GLFW_MOD_CONTROL)!=0;
        if(workspace!=null&&control&&key==GLFW.GLFW_KEY_C&&selectedBadge!=null){workspace.copyResource(selectedBadge);return true;}
        if(workspace!=null&&control&&key==GLFW.GLFW_KEY_C&&resource(node(selected))){workspace.copyResource(node(selected));return true;}
        if(workspace!=null&&editable()&&control&&key==GLFW.GLFW_KEY_V){selectedBadge=null;var p=centerWorld();selected=workspace.pasteResource(inCanvas(lastX,lastY)?(lastX-8-panX)/zoom:p[0],inCanvas(lastX,lastY)?(lastY-94-panY)/zoom:p[1]);refresh();return true;}
        if (editable() && hasControlDown() && key == GLFW.GLFW_KEY_Z) { history(undo, redo); return true; }
        if (editable() && hasControlDown() && key == GLFW.GLFW_KEY_Y) { history(redo, undo); return true; }
        if (editable() && key == GLFW.GLFW_KEY_DELETE && node(selected) != null) { mutate(this::deleteSelected); return true; }
        return super.keyPressed(key, scan, mods);
    }
    void saveGraph() { try { if(workspace!=null){workspace.save();return;}validate(); owner.graphSave(); } catch (RuntimeException e) { message = detail(e);if(e instanceof ZombiesNpcDraftValidation.Issue issue)focusIssue(issue); } }
    @Override public void onClose() { source = ""; if(workspace!=null)workspace.closeWorkspace();else owner.graphBack(); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() { boolean before = editable();if(workspace!=null)workspace.tick(); owner.tick(); if (before != editable()) refresh(); for (var child : children()) if (child instanceof EditBox box) box.tick(); }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        graphics = g;
        g.fill(0, 0, width, height, 0xFF0E151E);
        String info = Math.round(zoom * 100) + "%" + ((workspace==null?owner.graphDraft().dirty():workspace.dirty()) ? "  * " + tr("unsaved") : "");
        String heading=workspace==null?title.getString():"逻辑画布 · 战役编排："+workspace.campaignName();
        g.drawString(font,font.plainSubstrByWidth(heading,Math.max(24,width-font.width(info)-26)),8,6,0xFFE0EAF0,false);
        g.drawString(font, info, width - font.width(info) - 8, 6, 0xFF6ED6B0, false);
        if (!overlay) {
            g.enableScissor(8, 94, canvasRight, canvasBottom);
            g.fill(8, 94, canvasRight, canvasBottom, 0xFF101923);
            int spacing = Math.max(8, (int) (24 * zoom));
            int ox = (int) ((panX % spacing + spacing) % spacing), oy = (int) ((panY % spacing + spacing) % spacing);
            for (int x = 8 + ox; x < canvasRight; x += spacing) g.fill(x, 94, x + 1, canvasBottom, 0xFF1C2A37);
            for (int y = 94 + oy; y < canvasBottom; y += spacing) g.fill(8, y, canvasRight, y + 1, 0xFF1C2A37);
            if(workspace!=null)for(var section:workspace.sections())drawMap(g,section);
            if(workspace!=null)drawChapterRoutes(g);
            for(var f:flows)drawGroup(g,f);
            for(var f:flows)for(var requirement:f.rule().getAsJsonArray("requires")) {
                var predecessor=flows.stream().filter(v->v.scope().equals(f.scope())&&v.localKey().equals(requirement.getAsString())).findFirst().orElse(null);
                if(predecessor!=null){var from=ZombiesNpcSharedCanvas.completion(predecessor);var to=f.entry();if(from!=null)curve(g,sx(from)+NW*zoom,outputY(from,"completed"),sx(to),sy(to)+68*zoom,0xFFB895F5);}
            }
            for (var n : nodeList()) for (String p : nativePorts(n)) {
                String prefix=flow(n)==null?(contexts.get(n).scope().isBlank()?"":contexts.get(n).scope()+"::")+"_loose":flow(n).key(); String to=ZombiesNpcGraphDraft.target(n,p);var target=index.containsKey(prefix+"/"+to)?index.get(prefix+"/"+to).node():null;
                if(target!=null&&workspace!=null&&flow(n)!=null&&workspace.hideItemBridge(contexts.get(n).scope(),flow(n),n,p,target))continue;
                if (target != null) curve(g, sx(n) + NW * zoom, outputY(n, p), sx(target), sy(target) + 43 * zoom, p.equals("dependency")||p.equals("completed") ? 0xFFB895F5 : p.equals("onFalse") ? 0xFFED927A : 0xFF83D9BA);
            }
            for(var target:nodeList())if(target.has("condition"))for(var e:target.getAsJsonObject("condition").getAsJsonArray("tests")){
                var t=e.getAsJsonObject();if(!value(t,"kind","").equals("RULE_DONE"))continue;
                var f=flows.stream().filter(v->v.scope().equals(contexts.get(target).scope())&&v.localKey().equals(value(t,"reference",""))).findFirst().orElse(null);if(f==null)continue;var from=ZombiesNpcSharedCanvas.completion(f);
                if(from!=null)curve(g,sx(from)+NW*zoom,outputY(from,"completed"),sx(target),sy(target)+68*zoom,0xFFB895F5);
            }
            if(workspace!=null)for(var l:workspace.links()){
                if(workspace.isAttachment(l))continue;
                String fromKey=value(l,"from","").startsWith("node:")?workspace.viewKey(value(l,"from","")):workspace.resourceViewKey(value(l,"from",""),value(l,"fromResource",""));
                String toKey=value(l,"to","").startsWith("node:")?workspace.viewKey(value(l,"to","")):workspace.resourceViewKey(value(l,"to",""),value(l,"toResource",""));
                var a=index.get(fromKey);var b=index.get(toKey);if(a==null||b==null)continue;
                String p=resource(a.node())?"reference":dependencyOutput(a.node())&&value(l,"kind","").equals("REQUIRE")&&value(l,"port","").equals("done")?"dependency":workspace.graphPort(a.node(),workspace.tagPort(value(l,"from",""),value(l,"port","done")));boolean item=value(l,"kind","").equals("ITEM");
                var attached=nodeTags(a.node());int ai=-1;for(int j=0;j<attached.size();j++)if(!value(l,"fromResource","").isBlank()&&value(attached.get(j),"_resource","").equals(value(l,"fromResource","")))ai=j;
                if(ai>=0)curve(g,sx(a.node())+NW*zoom,sy(a.node())+(badgeY(a.node(),ai)+7)*zoom,sx(b.node()),sy(b.node())+43*zoom,0xFFB895F5);else if(item&&itemOutput(b.node()))curve(g,sx(b.node())+NW*zoom,outputY(b.node(),"item"),sx(a.node()),sy(a.node())+43*zoom,0xFFE9BD70);else curve(g,sx(a.node())+NW*zoom,outputY(a.node(),p),sx(b.node()),sy(b.node())+(item?92:43)*zoom,item?0xFFE9BD70:value(l,"kind","").equals("REQUIRE")?0xFFB895F5:0xFF83D9BA);
            }
            if (!source.isBlank() && node(source) != null) curve(g, sx(node(source)) + NW * zoom, outputY(node(source), port), mx, my, 0xFFFFDB80);
            for (var n : nodeList()) drawNode(g, n);
            if (index.isEmpty()&&workspace==null) g.drawCenteredString(font, tr("graph.empty"), (canvasRight + 8) / 2, 120, 0xFFA7BBC9);
            miniMap(g);
            g.disableScissor();
        }
        if (overlay || width >= 620) {
            g.fill(inspectorX, 94, inspectorX + inspectorWidth, canvasBottom, 0xFF192430);
            for (var draw : decorations) draw.run();
            if (inspector.size() > (canvasBottom - 100) / 24) g.fill(inspectorX + inspectorWidth - 3, 100, inspectorX + inspectorWidth - 1, 110, 0xFF78CDB1);
        }
        String status = !message.isBlank() ? message : workspace!=null?workspace.message():owner.graphMessage();
        g.drawString(font, font.plainSubstrByWidth(status, width - 16), 8, height - 30, 0xFFFFCE7E, false);
        g.drawString(font, font.plainSubstrByWidth(tr("graph.help"), width - 16), 8, height - 16, 0xFF92A8B9, false);
        super.render(g, mx, my, partial);
        if(my>=height-32&&my<height-19&&!status.isBlank())g.renderTooltip(font,Component.literal(status),mx,my);
    }
    private double[] mapBounds(String scope){var all=nodeList().stream().filter(n->!resource(n)&&contexts.get(n).scope().equals(scope)).toList();var offset=workspace.offset(scope);return new double[]{all.stream().mapToDouble(this::px).min().orElse(offset[0])-32,all.stream().mapToDouble(this::py).min().orElse(offset[1])-64,all.stream().mapToDouble(n->px(n)+NW).max().orElse(offset[0]+400)+32,all.stream().mapToDouble(n->py(n)+nodeHeight(n)).max().orElse(offset[1]+240)+32};}
    private void drawMap(GuiGraphics g,CampaignCanvasScreen.Section section){var b=mapBounds(section.scope());int x=(int)(8+panX+b[0]*zoom),y=(int)(94+panY+b[1]*zoom),right=(int)(8+panX+b[2]*zoom),bottom=(int)(94+panY+b[3]*zoom);g.fill(x,y,right,bottom,0x243B625E);g.fill(x,y,right,(int)(y+24*zoom),0xB03B766B);g.pose().pushPose();g.pose().translate(x+6*zoom,y+7*zoom,0);g.pose().scale((float)zoom,(float)zoom,1);g.drawString(font,workspace.chapterLabel(section.scope()),0,0,0xFFE0F6ED,false);g.pose().popPose();}
    private void drawChapterRoutes(GuiGraphics g){for(var route:workspace.chapterRoutes()){var a=mapBounds(route.from().scope());var b=mapBounds(route.to().scope());double x0=8+panX+a[2]*zoom,y0=94+panY+(a[1]+12)*zoom,x1=8+panX+b[0]*zoom,y1=94+panY+(b[1]+12)*zoom;if(route.from().scope().equals(route.to().scope()))continue;curve(g,x0,y0,x1,y1,0xFF72B8E0);int size=Math.max(2,(int)(4*zoom));g.fill((int)x0-size,(int)y0-size,(int)x0+size,(int)y0+size,0xFF72B8E0);g.fill((int)x1-size,(int)y1-size,(int)x1+size,(int)y1+size,0xFF72B8E0);if(x1-x0>75*zoom){String label="通关后继续";g.pose().pushPose();g.pose().translate((x0+x1)/2-font.width(label)*zoom/2,(y0+y1)/2-13*zoom,0);g.pose().scale((float)zoom,(float)zoom,1);g.drawString(font,label,0,0,0xFFA9D7F4,false);g.pose().popPose();}}}
    private int groupColor(ZombiesNpcSharedCanvas.Flow f) {int[] colors={0xFF4F91B5,0xFFB59053,0xFF67A682,0xFF9B79B5,0xFFB5767F};return colors[Math.floorMod(value(f.npc(),"id","").hashCode(),colors.length)];}
    private void drawGroup(GuiGraphics g,ZombiesNpcSharedCanvas.Flow f){
        var b=bounds(f);double x=8+panX+(b[0]-12)*zoom,y=94+panY+(b[1]-30)*zoom,w=(b[2]-b[0]+24)*zoom,h=(b[3]-b[1]+44)*zoom;
        if(x>canvasRight||x+w<8||y>canvasBottom||y+h<94)return;
        int color=groupColor(f);g.fill((int)x,(int)y,(int)(x+w),(int)(y+h),0x182B4255);
        g.fill((int)x,(int)y,(int)(x+w),(int)(y+24*zoom),color);
        g.pose().pushPose();g.pose().translate(x+5*zoom,y+7*zoom,0);g.pose().scale((float)zoom,(float)zoom,1);
        String name=value(f.npc().getAsJsonObject("appearance"),"name",value(f.npc(),"id",""));
        g.drawString(font,name+" ["+value(f.npc(),"id","")+"]  /  "+value(f.rule(),"id",""),0,0,0xFFFFFFFF,false);g.pose().popPose();
    }
    private void drawNode(GuiGraphics g, JsonObject n) {
        double x = sx(n), y = sy(n);
        if (x > canvasRight || x + NW * zoom < 8 || y > canvasBottom || y + nodeHeight(n) * zoom < 94) return;
        g.pose().pushPose(); g.pose().translate(x, y, 0); g.pose().scale((float) zoom, (float) zoom, 1);
        if(mapEvent(n)){
            g.fill(-1,-1,NW+1,89,key(n).equals(qualify(selected))?0xFFFFD36F:0xFF826AA3);g.fill(0,0,NW,88,0xFF263541);g.fill(0,0,NW,21,0xFF78619B);g.drawString(font,"地图事件",6,6,0xFFFFFFFF,false);g.drawString(font,font.plainSubstrByWidth(value(n,"name",""),NW-18),8,29,0xFFE3D5F4,false);g.fill(-4,39,4,47,0xFFB895F5);g.drawString(font,"前置",8,42,0xFFD2B9FA,false);g.fill(NW-4,64,NW+4,72,0xFFB895F5);g.drawString(font,"完成前置",NW-58,65,0xFFD2B9FA,false);g.drawString(font,"双击编辑事件",8,76,0xFF91B2C8,false);g.pose().popPose();return;
        }
        if(resource(n)){
            g.fill(-1,-1,NW+1,49,key(n).equals(qualify(selected))?0xFFFFD36F:0xFF716046);g.fill(0,0,NW,48,0xFF263541);
            try{var item=com.cdp.codpattern.app.zombies.item.ZombiesRequiredItem.parse(workspace.resourceItem(n));if(item.valid()&&!item.stack().isEmpty())g.renderItem(item.stack().orElseThrow(),6,6);}catch(RuntimeException ignored){}
            g.drawString(font,font.plainSubstrByWidth(workspace.resourceName(n),NW-34),27,9,0xFFE9D3A3,false);g.drawString(font,CampaignCanvasScreen.name(workspace.resourceKind(n)),8,29,0xFFA7BDCB,false);g.fill(-4,39,4,47,0xFFB895F5);if(!ports(n).isEmpty())g.fill(NW-4,39,NW+4,47,0xFFE9BD70);g.pose().popPose();return;
        }
        int color = switch (value(n, "type", "")) { case "ENTRY" -> 0xFF367AA4; case "BRANCH" -> 0xFF7D9A48; case "WAIT", "AWAIT", "INTERACT" -> 0xFF8A6AB0; case "CHOICE" -> 0xFF328E90; case "END" -> 0xFF667582; default -> 0xFFAC6776; };
        g.fill(-1, -1, NW + 1, nodeHeight(n) + 1, key(n).equals(qualify(selected)) ? 0xFFFFD36F : 0xFF3D5264);
        g.fill(0, 0, NW, nodeHeight(n), 0xFF1B2936); g.fill(0, 0, NW, 21, color);
        String title = value(n, "type", "").equals("ACTION") ? tr("kind." + value(n.getAsJsonObject("action"), "kind", "DIALOGUE")) : tr("graph.type." + value(n, "type", ""));
        g.drawString(font, font.plainSubstrByWidth(title, NW - 12), 6, 6, 0xFFFFFFFF, false);
        g.drawString(font, font.plainSubstrByWidth(summary(n).replace('\n', ' '), NW - 24), 10, 29, 0xFFCDDCE5, false);
        { g.fill(-4, 39, 4, 47, 0xFF8CD6F0); g.drawString(font, tr("graph.in"), 8, 42, 0xFF93ACBD, false); }
        if(Set.of("ENTRY","BRANCH","AWAIT").contains(value(n,"type",""))){g.fill(-4,64,4,72,0xFFB895F5);g.drawString(font,tr(value(n,"type","").equals("ENTRY")?"shared.dependency_in":"condition.reference"),8,65,0xFFD2B9FA,false);}
        if(itemInput(n)){g.fill(-4,88,4,96,0xFFE9BD70);g.drawString(font,"道具",8,89,0xFFE9D3A3,false);}
        for (String p : ports(n)) {
            int py = portOffset(n,p);
            String label = portLabel(n,p);
            g.drawString(font, label, NW - font.width(label) - 10, py - 3, 0xFFCADCE5, false);
            g.fill(NW - 4, py - 4, NW + 4, py + 4, p.equals("dependency")||p.equals("completed") ? 0xFFB895F5 : p.equals("onFalse") ? 0xFFED927A : 0xFF83D9BA);
        }
        var badges=nodeTags(n);for(int i=0;i<badges.size();i++){var badge=badges.get(i);int by=badgeY(n,i);boolean attached=resource(badge);String label=attached?"重要节点："+workspace.resourceName(badge):"检查点："+value(badge,"name","");String outlet=value(badge,"port","done");label+=" · "+workspace.outletName(n,outlet);g.fill(5,by,NW-5,by+14,attached?0xFF514068:0xFF3E394F);g.drawString(font,font.plainSubstrByWidth(label,NW-18),9,by+3,0xFFE2C7FF,false);}

        g.drawString(font, font.plainSubstrByWidth((flow(n)==null?tr("loose.label"):flow(n).localKey())+" / "+value(n,"id",""),NW-12), 8, nodeHeight(n) - 12, 0xFF91B2C8, false);
        g.pose().popPose();
    }
    private String summary(JsonObject n) {
        return switch (value(n, "type", "")) {
            case "ENTRY" -> tr("trigger." + value(flow(n)==null?null:flow(n).rule(), "trigger", "INTERACT"));
            case "WAIT" -> value(n, "seconds", "1") + " s";
            case "INTERACT" -> tr("interaction.summary");
            case "CHOICE" -> value(n,"text","");
            case "BRANCH", "AWAIT" -> {
                var c = n.getAsJsonObject("condition"); var tests = c.getAsJsonArray("tests");
                var t = tests.get(0).getAsJsonObject();
                yield tr("graph.match." + value(c, "match", "ALL")) + " · " + tr("graph.test." + value(t, "kind", "WAVE")) + (value(t, "kind", "").equals("WAVE") ? " ≥ " + value(t, "value", "1") : "") + (tests.size() > 1 ? " +" + (tests.size() - 1) : "");
            }
            case "ACTION" -> {
                var a = n.getAsJsonObject("action");
                yield switch (value(a, "kind", "")) {
                    case "DIALOGUE", "MAP_EVENT", "CAMPAIGN" -> value(a, "text", "");
                    case "TAKE_ITEM", "GIVE_ITEM" -> value(a, "item", "") + " × " + value(a, "count", "1");
                    case "OPEN_BARRIER" -> tr("barrier", value(a, "barrierGroup", "1"));
                    case "SET_BLOCK" -> value(a, "block", "") + (a.has("placements") ? " × " + a.getAsJsonArray("placements").size() : "");
                    default -> value(a, "target", tr("self"));
                };
            }
            default -> tr(Boolean.parseBoolean(value(n,"complete","true"))?"end.complete":"end.retry");
        };
    }
    private void curve(GuiGraphics g,double x0,double y0,double x1,double y1,int color){
        if(x1>=x0){double bend=Math.max(2,Math.min(150*zoom,(x1-x0)*.45));bezier(g,x0,y0,x0+bend,y0,x1-bend,y1,x1,y1,color);}
        else{double margin=60*zoom,turn=35*zoom;
            double route=Math.max(y0,y1)+zoom*Math.min(120,50+Math.abs(x1-x0)/zoom*.08);
            bezier(g,x0,y0,x0+margin,y0,x0+margin,route,x0+turn,route,color);
            segment(g,x0+turn,route,x1-turn,route,color);
            bezier(g,x1-turn,route,x1-margin,route,x1-margin,y1,x1,y1,color);
        }
        double arrow=Math.max(1.5,5*zoom);segment(g,x1-arrow,y1-arrow*.6,x1,y1,color);segment(g,x1-arrow,y1+arrow*.6,x1,y1,color);
    }
    private void bezier(GuiGraphics g,double ax,double ay,double bx,double by,double cx,double cy,double dx,double dy,int color){
        double length=Math.hypot(bx-ax,by-ay)+Math.hypot(cx-bx,cy-by)+Math.hypot(dx-cx,dy-cy);
        int count=Math.max(16,Math.min(512,(int)Math.ceil(length/2)));double px=ax,py=ay;
        for(int i=1;i<=count;i++){double t=(double)i/count,u=1-t;double x=u*u*u*ax+3*u*u*t*bx+3*u*t*t*cx+t*t*t*dx,y=u*u*u*ay+3*u*u*t*by+3*u*t*t*cy+t*t*t*dy;segment(g,px,py,x,y,color);px=x;py=y;}
    }
    private void segment(GuiGraphics g,double ax,double ay,double bx,double by,int color){
        if(Math.max(ax,bx)<8||Math.min(ax,bx)>canvasRight||Math.max(ay,by)<94||Math.min(ay,by)>canvasBottom)return;
        double length=Math.hypot(bx-ax,by-ay);if(length<.001)return;
        double scale=Math.max(.4,Math.min(1,Math.sqrt(zoom)));
        double nx=-(by-ay)/length*scale,ny=(bx-ax)/length*scale;
        var buffer=g.bufferSource().getBuffer(net.minecraft.client.renderer.RenderType.gui());var matrix=g.pose().last().pose();
        int r=(color>>16)&255,green=(color>>8)&255,b=color&255;
        for(int strip=0;strip<3;strip++){
            double left=strip==0?-1.3:strip==1?-.65:.65,right=strip==0?-.65:strip==1?.65:1.3;
            int a0=strip==0?0:255,a1=strip==2?0:255;
            buffer.vertex(matrix,(float)(ax+nx*left),(float)(ay+ny*left),0).color(r,green,b,a0).endVertex();
            buffer.vertex(matrix,(float)(ax+nx*right),(float)(ay+ny*right),0).color(r,green,b,a1).endVertex();
            buffer.vertex(matrix,(float)(bx+nx*right),(float)(by+ny*right),0).color(r,green,b,a1).endVertex();
            buffer.vertex(matrix,(float)(bx+nx*left),(float)(by+ny*left),0).color(r,green,b,a0).endVertex();
        }
    }
    private void miniMap(GuiGraphics g) {
        var all = nodeList(); if (all.isEmpty() || canvasBottom - 94 < 180 || canvasRight < 400) return;
        int x = 14, y = canvasBottom - 64, w = 104, h = 58;
        double minX = all.stream().mapToDouble(n -> px(n)).min().orElse(0), minY = all.stream().mapToDouble(n -> py(n)).min().orElse(0);
        double bw = all.stream().mapToDouble(n -> px(n) + NW).max().orElse(NW) - minX;
        double bh = all.stream().mapToDouble(n -> py(n) + NH).max().orElse(NH) - minY;
        double s = Math.min((w - 12) / bw, (h - 12) / bh);
        g.fill(x, y, x+w, y+h, 0xDD293847);
        for (var n : all) {
            int nx = x+6+(int)((px(n)-minX)*s), ny = y+6+(int)((py(n)-minY)*s);
            g.fill(nx, ny, nx+Math.max(3,(int)(NW*s)), ny+Math.max(2,(int)(NH*s)), key(n).equals(qualify(selected)) ? 0xFFFFD36F : 0xFF88B3C7);
        }
    }
    private static String detail(Throwable error) { while (error.getCause() != null) error = error.getCause(); return error.getMessage() == null ? error.toString() : error.getMessage(); }
}
