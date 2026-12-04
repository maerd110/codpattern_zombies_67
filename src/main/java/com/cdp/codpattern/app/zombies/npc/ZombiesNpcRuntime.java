package com.cdp.codpattern.app.zombies.npc;

import com.cdp.codpattern.app.zombies.service.navigation.NavigationWorldChanges;
import com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesMap;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class ZombiesNpcRuntime {
    private static final Set<ZombiesNpcRuntime> ACTIVE = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final ZombiesMap map;
    private ZombiesNpcConfig config = ZombiesNpcConfig.empty();
    private final Map<String, ZombiesNpcEntity> entities = new LinkedHashMap<>();
    private final Map<String, String> dialogues = new HashMap<>();
    private final Set<String> completed = new HashSet<>();
    private final Map<UUID, Long> lastInteraction = new HashMap<>();
    private final Map<String, Sequence> sequences = new LinkedHashMap<>();
    private boolean preview, staging;
    private final Set<String> absent = new HashSet<>(), published = new HashSet<>();
    private final Set<net.minecraft.world.level.ChunkPos> chunks = new HashSet<>();
    private static final net.minecraft.server.level.TicketType<String> NPC_TICKET =
            net.minecraft.server.level.TicketType.create("zombies-story-npc", String::compareTo);

    public ZombiesNpcRuntime(ZombiesMap map) { this.map = map; }
    public Map<String,Boolean> campaignActors(){var result=new LinkedHashMap<String,Boolean>();entities.forEach((id,e)->result.put(id,e.storyAlive()));return result;}
    public Map<String,String> campaignActorStates(){var out=new LinkedHashMap<String,String>();entities.forEach((id,e)->out.put(id,absent.contains(id)?"hidden":e.storyAlive()?"alive":"dead"));return out;}
    public void campaignActor(String id,String value){var e=entities.get(id);if(e!=null){if(!value.equals("hidden")&&e.storyAlive()!=value.equals("alive"))e.apply(new ZombiesNpcConfig.Appearance(null,null,null,value.equals("alive"),null));setPresent(id,!value.equals("hidden"));}}
    private void setPresent(String id,boolean present){
        if(present)absent.remove(id);else absent.add(id);
        if(staging)return;
        var e=entities.get(id);if(e==null)return;
        if(!present&&published.remove(id)){
            var appearance=e.snapshotAppearance();var tag=e.saveWithoutId(new net.minecraft.nbt.CompoundTag());e.discard();
            var replacement=ZombiesNpcRegister.NPC.get().create(level());if(replacement==null)throw new IllegalStateException("Cannot create NPC");replacement.load(tag);replacement.setUUID(UUID.randomUUID());replacement.bind(this,id);replacement.apply(appearance);entities.put(id,replacement);
        }else if(present&&!published.contains(id))publish(id);
    }
    private void publish(String id){var e=entities.get(id);keepLoaded(e.blockPosition());if(!level().addFreshEntity(e))throw new IllegalStateException("Cannot spawn NPC "+id);published.add(id);}
    public void captureCampaign(com.google.gson.JsonObject state){
        state.add("npcRules",ZombiesNpcRepository.GSON.toJsonTree(completed));var local=new com.google.gson.JsonObject();entities.forEach((id,e)->{var n=new com.google.gson.JsonObject();n.add("appearance",ZombiesNpcRepository.GSON.toJsonTree(e.snapshotAppearance()));n.addProperty("present",!absent.contains(id));n.addProperty("alive",e.storyAlive());n.addProperty("pose",e.basePosture());n.addProperty("x",e.getX());n.addProperty("y",e.getY());n.addProperty("z",e.getZ());n.addProperty("yaw",e.getYRot());local.add(id,n);});state.add("npcs",local);
        var programs=new com.google.gson.JsonArray();for(var s:sequences.values())if(s.rule!=null){var n=new com.google.gson.JsonObject();n.addProperty("npc",s.npc.id());n.addProperty("rule",s.rule.id());n.addProperty("cursor",s.cursor);n.addProperty("index",s.index);n.addProperty("line",s.line);n.addProperty("segment",s.segment);n.addProperty("remaining",Math.max(0,s.due-level().getGameTime()));n.addProperty("nodeStarted",s.nodeStarted);n.addProperty("executedAction",s.executedAction);n.addProperty("actionCompleted",s.actionCompleted);n.addProperty("interactionReceived",s.interactionReceived);if(s.actor!=null)n.addProperty("actor",s.actor.getUUID().toString());programs.add(n);}state.add("npcPrograms",programs);
    }
    public void restoreCampaign(com.google.gson.JsonObject state){
        if(state.has("npcRules"))for(var id:state.getAsJsonArray("npcRules"))completed.add(id.getAsString());
        if(state.has("npcs"))for(var pair:state.getAsJsonObject("npcs").entrySet()){var e=entities.get(pair.getKey());if(e==null)throw new IllegalArgumentException("检查点引用的 NPC 已被删除："+pair.getKey());var n=pair.getValue().getAsJsonObject();if(n.has("appearance"))e.apply(ZombiesNpcRepository.GSON.fromJson(n.get("appearance"),ZombiesNpcConfig.Appearance.class));e.apply(new ZombiesNpcConfig.Appearance(null,null,ZombiesNpcConfig.Pose.values()[n.get("pose").getAsInt()],n.get("alive").getAsBoolean(),new ZombiesNpcConfig.Position(n.get("x").getAsDouble(),n.get("y").getAsDouble(),n.get("z").getAsDouble(),n.get("yaw").getAsFloat())));if(n.has("present"))setPresent(pair.getKey(),n.get("present").getAsBoolean());}
        if(state.has("npcPrograms"))for(var value:state.getAsJsonArray("npcPrograms")){var n=value.getAsJsonObject();var npc=config.npcs().stream().filter(v->v.id().equals(n.get("npc").getAsString())).findFirst().orElseThrow(()->new IllegalArgumentException("检查点中的 NPC 已被删除"));var rule=npc.rules().stream().filter(r->r.id().equals(n.get("rule").getAsString())).findFirst().orElseThrow(()->new IllegalArgumentException("检查点中的规则已被删除"));var actor=map.npcPlayers().stream().filter(p->n.has("actor")&&p.getUUID().toString().equals(n.get("actor").getAsString())).findFirst().orElseGet(()->map.npcPlayers().stream().findFirst().orElse(null));var s=new Sequence(npc,rule,rule.trigger()==ZombiesNpcConfig.Trigger.AUTO?null:actor,rule.executableActions());s.index=n.get("index").getAsInt();s.line=n.get("line").getAsInt();s.segment=n.get("segment").getAsInt();s.nodeStarted=n.get("nodeStarted").getAsBoolean();s.executedAction=n.get("executedAction").getAsBoolean();s.actionCompleted=n.get("actionCompleted").getAsBoolean();s.interactionReceived=n.get("interactionReceived").getAsBoolean();s.due=level().getGameTime()+n.get("remaining").getAsLong();if(s.graphNodes!=null){s.cursor=n.get("cursor").getAsString();var node=s.graphNodes.get(s.cursor);if(node==null)throw new IllegalArgumentException("检查点中的节点已被删除");if(node.type()==ZombiesNpcGraph.Type.CHOICE)s.nodeStarted=false;}sequences.put(npc.id(),s);}
    }
    public List<ZombiesNpcEntity> supportNpcs(){return entities.entrySet().stream().filter(e->!absent.contains(e.getKey())).map(Map.Entry::getValue).filter(n->n.storyAlive()&&n.combat.active()).toList();}
    boolean managementPaused(ZombiesNpcEntity npc){return map.coopRuntime().managementPaused(npc);}
    boolean combatAllowed(){return !preview&&map.currentPhase().isRoundRunning();}
    boolean combatTarget(net.minecraft.world.entity.Entity entity){
        return entity instanceof net.minecraft.world.entity.LivingEntity living&&living.isAlive()&&entity.level()==level()
            && com.cdp.codpattern.app.match.runtime.ModeEntityOwnershipRegistry.instance().entryOf(living)
                .map(e->e.roomId().mapName().equals(map.getMapName())&&com.cdp.codpattern.app.match.GameModeRegistry.canonicalize(e.roomId().gameType()).equals(com.cdp.codpattern.app.match.BuiltInGameModes.ZOMBIES)).orElse(false);
    }
    List<ServerPlayer> combatPlayers(){return map.npcPlayers().stream().filter(p->p.isAlive()&&!p.isSpectator()&&p.serverLevel()==level()&&map.isAliveSurvivor(p.getUUID())).toList();}
    boolean insideCombatArea(net.minecraft.world.phys.Vec3 point){return inBox(BlockPos.containing(point),map.getMapArea().pos1(),map.getMapArea().pos2());}
    private ServerLevel level() { return map.getServerLevel(); }

    public void validate(ZombiesNpcConfig candidate) {validate(candidate,null);}
    public void validate(ZombiesNpcConfig candidate,com.cdp.codpattern.app.zombies.scenario.ZombiesScenarioConfig scenario) {
        for (var npc : candidate.npcs()) {
            com.cdp.codpattern.app.zombies.service.ZombiesStartupDiagnostics.check(npc.id()+" / 外观与位置", () -> validateAppearance(npc.appearance()));
            for (var rule : npc.rules()) {
                if (!rule.requiredItem().isBlank()) ZombiesNpcInventory.parse(rule.requiredItem());
                for (int group : rule.openedBarriers()) requireBarrier(group);
                if(rule.graph()!=null&&rule.graph().entry().initialization()!=null){validateAppearance(rule.graph().entry().initialization().whenTrue());validateAppearance(rule.graph().entry().initialization().whenFalse());}
                if (rule.graph() != null) for (var node : rule.graph().nodes()) for (var condition : node.conditions()) for (var test : condition.tests()) {
                    switch (test.kind()) {
                        case BARRIER -> requireBarrier(test.value());
                        case ITEM_ROOM, ITEM_ACTOR -> ZombiesNpcInventory.parse(test.item());
                        default -> { }
                    }
                }
                for (var action : rule.executableActions()) com.cdp.codpattern.app.zombies.service.ZombiesStartupDiagnostics.check(npc.id()+" / "+rule.id()+" / "+action.kind(), () -> { switch (action.kind()) {
                    case NPC -> { if (action.appearance() != null) validateAppearance(action.appearance()); }
                    case SET_BLOCK -> {
                      for (var placement : action.blockPlacements()) {
                        validateSceneCell(blockPos(placement.position()));
                        parseBlock(placement.block());
                      }
                    }
                    case MAP_EVENT -> {if(scenario==null)map.scenarioRuntime().requireEvent(action.text());else if(scenario.events().stream().noneMatch(e->e.id().equals(action.text()))&&scenario.tasks().stream().noneMatch(e->e.id().equals(action.text())))throw new IllegalArgumentException("未知地图事件："+action.text());}
                    case OPEN_BARRIER -> requireBarrier(action.barrierGroup());
                    case TAKE_ITEM, GIVE_ITEM -> ZombiesNpcInventory.parse(action.item());
                    default -> { }
                } });
            }
        }
    }

    /** Geometry ownership is shared by generic scene snapshots and strict NPC block actions. */
    public void validateSceneCell(BlockPos pos) {
        validatePosition(new ZombiesNpcConfig.Position(pos.getX(),pos.getY(),pos.getZ(),0));
        // Barrier blocks and configured interactive objects have their own reset owners.
        for (var barrier : map.barriers()) {
            if (inBox(pos, barrier.areaFrom(), barrier.areaTo())) throw new IllegalArgumentException("NPC block overlaps barrier " + barrier.objectId());
        }
        var objects = map.objects();
        boolean occupied = java.util.stream.Stream.of(
                objects.weaponWalls().stream().map(value -> value.pos()),
                objects.ammoBoxes().stream().map(value -> value.pos()),
                objects.armorStations().stream().map(value -> value.pos()),
                objects.powerSwitch().stream().map(value -> value.pos()),
                objects.sodaMachines().stream().map(value -> value.pos()),
                objects.ultimateMachines().stream().map(value -> value.pos()),
                objects.mysteryBoxes().stream().map(value -> value.pos()))
                .flatMap(stream -> stream).anyMatch(pos::equals);
        if (occupied || objects.windows().stream().anyMatch(window -> inBox(pos, window.areaFrom(), window.areaTo()))) {
            throw new IllegalArgumentException("NPC block overlaps a configured map object " + pos);
        }
    }

    public void validateSceneRegion(BlockPos from,BlockPos to){
        validatePosition(new ZombiesNpcConfig.Position(from.getX(),from.getY(),from.getZ(),0));validatePosition(new ZombiesNpcConfig.Position(to.getX(),to.getY(),to.getZ(),0));
        var bounds=new net.minecraft.world.phys.AABB(from).minmax(new net.minecraft.world.phys.AABB(to));
        for(var barrier:map.barriers())if(bounds.intersects(new net.minecraft.world.phys.AABB(barrier.areaFrom()).minmax(new net.minecraft.world.phys.AABB(barrier.areaTo()))))throw new IllegalArgumentException("NPC block overlaps barrier "+barrier.objectId());
        var objects=map.objects();var occupied=java.util.stream.Stream.of(objects.weaponWalls().stream().map(v->v.pos()),objects.ammoBoxes().stream().map(v->v.pos()),objects.armorStations().stream().map(v->v.pos()),objects.powerSwitch().stream().map(v->v.pos()),objects.sodaMachines().stream().map(v->v.pos()),objects.ultimateMachines().stream().map(v->v.pos()),objects.mysteryBoxes().stream().map(v->v.pos())).flatMap(v->v).filter(p->inBox(p,from,to)).findFirst();
        if(occupied.isPresent()||objects.windows().stream().anyMatch(w->bounds.intersects(new net.minecraft.world.phys.AABB(w.areaFrom()).minmax(new net.minecraft.world.phys.AABB(w.areaTo())))))throw new IllegalArgumentException("NPC block overlaps a configured map object "+occupied.orElse(from));
    }

    private void requireBarrier(int group) {
        if (map.barriers().stream().noneMatch(barrier -> barrier.group() == group)) throw new IllegalArgumentException("Unknown barrier group " + group);
    }

    private void validateAppearance(ZombiesNpcConfig.Appearance appearance) {
        if(appearance.combat()!=null&&appearance.combat().mode()!=ZombiesNpcConfig.CombatMode.OFF&&!appearance.combat().gun().isBlank())ZombiesNpcCombat.gun(appearance.combat().gun());
        if (appearance.playerSkin()==null && appearance.skin() != null && (ResourceLocation.tryParse(appearance.skin()) == null || !appearance.skin().endsWith(".png"))) {
            throw new IllegalArgumentException("Skin must be a resource location ending in .png");
        }
        if (appearance.position() != null) validatePosition(appearance.position());
    }

    private void validatePosition(ZombiesNpcConfig.Position position) {
        BlockPos pos = blockPos(position);
        if (!inBox(pos, map.getMapArea().pos1(), map.getMapArea().pos2())
                || level().isOutsideBuildHeight(pos) || !level().getWorldBorder().isWithinBounds(pos)) {
            throw new IllegalArgumentException("NPC position outside map " + pos);
        }
    }

    private static boolean inBox(BlockPos pos, BlockPos from, BlockPos to) {
        return pos.getX() >= Math.min(from.getX(), to.getX()) && pos.getX() <= Math.max(from.getX(), to.getX())
                && pos.getY() >= Math.min(from.getY(), to.getY()) && pos.getY() <= Math.max(from.getY(), to.getY())
                && pos.getZ() >= Math.min(from.getZ(), to.getZ()) && pos.getZ() <= Math.max(from.getZ(), to.getZ());
    }

    private BlockState parseBlock(String specification) {
        try {
            var result = BlockStateParser.parseForBlock(level().holderLookup(Registries.BLOCK), specification, false);
            BlockState state = result.blockState();
            requireStableBlock(state);
            return state;
        } catch (CommandSyntaxException exception) {
            throw new IllegalArgumentException("Invalid NPC block " + specification, exception);
        }
    }

    public static boolean supportsStoryBlock(BlockState state) {
        try { requireStableBlock(state); return true; }
        catch (IllegalArgumentException unsupported) { return false; }
    }

    private static void requireStableBlock(BlockState state) {
        // These vanilla implementations have no on-place/on-remove world mutations. Shape and
        // neighbour updates are suppressed so a story cell has a complete, bounded undo record.
        Set<Class<?>> supported = Set.of(
                net.minecraft.world.level.block.Block.class,
                net.minecraft.world.level.block.AirBlock.class,
                net.minecraft.world.level.block.StairBlock.class,
                net.minecraft.world.level.block.SlabBlock.class,
                net.minecraft.world.level.block.WallBlock.class,
                net.minecraft.world.level.block.FenceBlock.class,
                net.minecraft.world.level.block.FenceGateBlock.class,
                net.minecraft.world.level.block.DoorBlock.class,
                net.minecraft.world.level.block.TrapDoorBlock.class,
                net.minecraft.world.level.block.IronBarsBlock.class,
                net.minecraft.world.level.block.GlassBlock.class,
                net.minecraft.world.level.block.HalfTransparentBlock.class,
                net.minecraft.world.level.block.RotatedPillarBlock.class);
        if (!supported.contains(state.getBlock().getClass()) || !state.getFluidState().isEmpty()
                || state.isRandomlyTicking() || state.hasBlockEntity()) {
            throw new IllegalArgumentException("NPC 方块动作支持静态建筑方块、门和空气，不能操作会扩散、掉落或保存数据的方块");
        }
    }

    private static BlockPos blockPos(ZombiesNpcConfig.Position position) { return BlockPos.containing(position.x(), position.y(), position.z()); }

    void keepLoaded(BlockPos pos) {
        var chunk = new net.minecraft.world.level.ChunkPos(pos);
        if (chunks.add(chunk)) level().getChunkSource().addRegionTicket(NPC_TICKET, chunk, 2, map.getMapName());
        level().getChunk(pos);
    }

    public void start(ZombiesNpcConfig next, boolean isPreview) {
        validate(next);
        reset();
        config = next;absent.clear();published.clear();staging=true;
        preview = isPreview;
        if (!next.npcs().isEmpty()) ACTIVE.add(this);
        try {
            for (var npc : config.npcs()) {
                ZombiesNpcEntity entity = ZombiesNpcRegister.NPC.get().create(level());
                if (entity == null) throw new IllegalStateException("Cannot create NPC");
                entity.bind(this, npc.id());
                entity.apply(npc.appearance());
                if (isPreview) entity.setInvulnerable(true);
                if(Boolean.FALSE.equals(npc.appearance().present()))absent.add(npc.id());
                entities.put(npc.id(), entity);
                dialogues.put(npc.id(), npc.dialogue());
            }
            if(!isPreview){
                boolean resumed=com.cdp.codpattern.app.zombies.campaign.CampaignRuntime.prepareNpcs(map);
                if(!resumed)for(var npc:config.npcs())for(var rule:npc.rules())if(rule.trigger()==ZombiesNpcConfig.Trigger.INITIAL)initialize(npc,rule);
            }
            staging=false;for(var id:entities.keySet())if(!absent.contains(id))publish(id);
        } catch (RuntimeException failure) {
            staging=false;reset();
            throw failure;
        }
        releaseUnusedChunks();
    }

    private void initialize(ZombiesNpcConfig.Npc npc,ZombiesNpcConfig.Rule rule){
        var entry=rule.graph().entry();if(entry.initialization()!=null){boolean passed=(entry.condition()==null||condition(entry.condition(),null))&&com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.ready(map,com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.key(map,npc.id(),rule.id(),entry.id()),null);var appearance=passed?entry.initialization().whenTrue():entry.initialization().whenFalse();entities.get(npc.id()).apply(appearance);if(appearance.present()!=null)setPresent(npc.id(),appearance.present());com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.reached(map,npc.id(),rule.id(),entry.id(),passed?"true":"false",null);String next=passed?entry.next():entry.onFalse();if(next.isBlank())completed.add(npc.id()+"."+rule.id());else{var sequence=new Sequence(npc,rule,null,List.of());sequence.cursor=next;sequence.due=level().getGameTime();sequences.put(npc.id(),sequence);}return;}

        var nodes=new HashMap<String,ZombiesNpcGraph.Node>();rule.graph().nodes().forEach(n->nodes.put(n.id(),n));String cursor=rule.graph().entry().id();
        for(int steps=0;steps<256;steps++){
            var node=nodes.get(cursor);String next=node.next(),port="done";
            if(!com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.ready(map,com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.key(map,npc.id(),rule.id(),node.id()),null))throw new IllegalArgumentException("生成前初始化依赖尚未发生的流程，请改用状态条件判断");
            switch(node.type()){
                case BRANCH->{boolean passed=condition(node.condition(),null);next=passed?node.next():node.onFalse();port=passed?"true":"false";}
                case ACTION->executeAction(node.action(),node.action().target()==null?npc.id():node.action().target(),null);
                case END->{completed.add(npc.id()+"."+rule.id());com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.reached(map,npc.id(),rule.id(),node.id(),port,null);return;}
                case ENTRY->{} default->throw new IllegalArgumentException("不支持的生成前节点");
            }
            com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.reached(map,npc.id(),rule.id(),node.id(),port,null);cursor=next;
        }throw new IllegalArgumentException("生成前初始化链过长");
    }
    private void releaseUnusedChunks() {
        var occupied = entities.values().stream().map(entity -> new net.minecraft.world.level.ChunkPos(entity.blockPosition()))
                .collect(java.util.stream.Collectors.toSet());
        chunks.removeIf(chunk -> {
            if (occupied.contains(chunk)) return false;
            level().getChunkSource().removeRegionTicket(NPC_TICKET, chunk, 2, map.getMapName());
            return true;
        });
    }

    public void tick(int wave) {
        if (preview || !map.currentPhase().isRoundRunning()) return;
        for (var sequence : List.copyOf(sequences.values())) advance(sequence);
        if (!map.currentPhase().isRoundRunning()) return;
        for (var npc : config.npcs()) {
            if (absent.contains(npc.id()) || sequences.containsKey(npc.id())) continue;
            for (var rule : npc.rules()) {
                if (rule.trigger() == ZombiesNpcConfig.Trigger.AUTO && eligible(npc, rule, wave)) {
                    startSequence(npc, rule, null);
                    break;
                }
            }
        }
    }

    private boolean eligible(ZombiesNpcConfig.Npc npc, ZombiesNpcConfig.Rule rule, int wave) { return eligible(npc,rule,wave,null); }
    private boolean eligible(ZombiesNpcConfig.Npc npc, ZombiesNpcConfig.Rule rule, int wave, ServerPlayer actor) {
        return !completed.contains(npc.id() + "." + rule.id())
                && rule.eligible(wave, map::npcBarrierOpen, completed)
                && (rule.graph()==null || com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.ready(map,com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.key(map,npc.id(),rule.id(),rule.graph().entry().id()),actor))
                && (rule.requiredItem().isBlank() || map.npcPlayers().stream()
                        .anyMatch(player -> ZombiesNpcInventory.contains(player, rule.requiredItem(), rule.requiredCount())));
    }

    public void interact(ServerPlayer player, String id, ZombiesNpcEntity entity) {
        if (preview || !map.currentPhase().isRoundRunning() || !map.isAliveSurvivor(player.getUUID())
                || player.level() != level() || entities.get(id) != entity || entity.isRemoved()
                || absent.contains(id) || !entity.storyAlive() || player.distanceToSqr(entity) > 36) return;
        long now = level().getGameTime();
        if (now - lastInteraction.getOrDefault(player.getUUID(), now - 10) < 10) return;
        lastInteraction.put(player.getUUID(), now);
        if (sequences.containsKey(id)) {
            var sequence=sequences.get(id);
            if(sequence.actor!=null && sequence.actor.getUUID().equals(player.getUUID()) && sequence.graphNodes!=null) {
                var node=sequence.graphNodes.get(sequence.cursor);
                if(node.type()==ZombiesNpcGraph.Type.INTERACT && sequence.nodeStarted && now>sequence.armedAt) {
                    sequence.interactionReceived=true;sequence.due=now;advance(sequence);return;
                }
                if(node.type()==ZombiesNpcGraph.Type.CHOICE && sequence.nodeStarted) {openDialogue(sequence,node);return;}
            }
            reportPending(player,sequence); return;
        }
        var npc = config.npcs().stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow();
        for (var rule : npc.rules()) {
            if (rule.trigger() == ZombiesNpcConfig.Trigger.INTERACT && eligible(npc, rule, map.npcWave(),player)) {
                startSequence(npc, rule, player);
                return;
            }
        }
        if (npc.rules().stream().anyMatch(rule -> rule.graph() != null)) {
            if(!config.debug() || !player.hasPermissions(2))return;
            for(var rule:npc.rules())if(rule.trigger()==ZombiesNpcConfig.Trigger.INTERACT&&!completed.contains(id+"."+rule.id())) {
                player.sendSystemMessage(Component.literal("规则 "+rule.id()+" 的入口条件未满足：最低波次 "+rule.minWave()+"，屏障 "+rule.openedBarriers()+"，前置规则 "+rule.requires()+(rule.requiredItem().isBlank()?"":"，所需物品 "+rule.requiredItem()+" × "+rule.requiredCount())));return;
            }
            player.sendSystemMessage(Component.literal("该 NPC 的交互规则本局已完成。"));return;
        }
        String dialogue = dialogues.getOrDefault(id, "");
        if (!dialogue.isBlank()) startSequence(npc, null, player);
    }

    private void startSequence(ZombiesNpcConfig.Npc npc, ZombiesNpcConfig.Rule rule, ServerPlayer player) {
        List<ZombiesNpcConfig.Action> actions = rule == null
                ? List.of(new ZombiesNpcConfig.Action(ZombiesNpcConfig.Kind.DIALOGUE, null, null,
                        dialogues.getOrDefault(npc.id(), ""), null, 0, null, null, 0)) : rule.actions();
        var sequence = new Sequence(npc, rule, player, actions);
        sequence.due = level().getGameTime() + (sequence.graphNodes == null ? delay(sequence, 0) : 0);
        sequences.put(npc.id(), sequence);
        advance(sequence);
    }

    private int delay(Sequence sequence, int index) {
        var action = sequence.actions.get(index);
        double seconds = action.delaySeconds() != null ? action.delaySeconds()
                : index == 0 || sequence.rule == null ? 0 : sequence.rule.actionIntervalSeconds();
        return ZombiesNpcConfig.intervalTicks(seconds);
    }

    private void advance(Sequence sequence) {
        long now = level().getGameTime();
        if(sequence.view!=null && !canConverse(sequence)) closeDialogue(sequence);
        if (now < sequence.due) return;
        ServerPlayer actor = sequence.actor;
        if (actor != null) {
            ServerPlayer online = level().getServer().getPlayerList().getPlayer(actor.getUUID());
            if (online != null) sequence.actor = actor = online;
            if (actor.isRemoved() || actor.level() != level() || !map.isAliveSurvivor(actor.getUUID())) {
                sequence.due = now + 20;
                return;
            }
        }
        try {
            if (sequence.graphNodes != null) { advanceGraph(sequence, now); return; }
            while (sequence.index < sequence.actions.size()) {
                var action = sequence.actions.get(sequence.index);
                String target = action.target() == null ? sequence.npc.id() : action.target();
                if (action.kind() == ZombiesNpcConfig.Kind.DIALOGUE) {
                    String[] lines = action.text().split("\\n", -1);
                    int interval = ZombiesNpcConfig.intervalTicks(action.dialogueIntervalSeconds() == null
                            ? sequence.npc.dialogueIntervalSeconds() : action.dialogueIntervalSeconds());
                    while (sequence.line < lines.length) {
                        say(target, lines[sequence.line++]);
                        if (sequence.line < lines.length && interval > 0) {
                            sequence.due = now + interval;
                            return;
                        }
                    }
                } else executeAction(action, target, actor);
                sequence.blockedMessage = "";
                sequence.line = 0;
                sequence.index++;
                if (sequence.index < sequence.actions.size()) {
                    sequence.due = now + delay(sequence, sequence.index);
                    if (sequence.due > now) return;
                }
            }
            if (sequence.rule != null) completed.add(sequence.npc.id() + "." + sequence.rule.id());
            sequences.remove(sequence.npc.id());
            releaseUnusedChunks();
        } catch (IllegalArgumentException blocked) {
            if (actor == null) {
                com.mojang.logging.LogUtils.getLogger().error("Automatic NPC sequence failed in {}", map.getMapName(), blocked);
                map.failNpcRound();
                return;
            }
            if (!blocked.getMessage().equals(sequence.blockedMessage)) {
                actor.sendSystemMessage(Component.literal(blocked.getMessage()));
                sequence.blockedMessage = blocked.getMessage();
            }
            sequence.due = now + 20;
        } catch (RuntimeException failure) {
            com.mojang.logging.LogUtils.getLogger().error("NPC sequence failed in {}", map.getMapName(), failure);
            map.failNpcRound();
        }
    }

    private void reportPending(ServerPlayer actor,Sequence sequence){
        if(actor==null || !config.debug() || !actor.hasPermissions(2))return;String text="剧情正在按设置的间隔执行，请稍候。";
        if(sequence.graphNodes!=null){var node=sequence.graphNodes.get(sequence.cursor);if(node.type()==ZombiesNpcGraph.Type.AWAIT){
            var details=new java.util.ArrayList<String>();for(var test:node.condition().tests())details.add((test.negated()?"不满足 ":"")+switch(test.kind()){
                case WAVE->"波次达到 "+test.value();case BARRIER->"屏障已开启 "+test.value();case RULE_DONE->"规则已完成 "+test.reference();case NPC_ALIVE->"NPC 存活 "+test.reference();case NPC_STATE->"NPC 状态 "+test.reference()+" = "+test.item();case ITEM_ROOM,ITEM_ACTOR->"持有 "+test.item()+" × "+test.count();case CAMPAIGN_STATE->"战役状态 "+test.reference()+" = "+test.item();case CAMPAIGN_ITEM->"剧情仓库 "+test.reference()+" × "+test.count();});
            text="等待条件（"+(node.condition().match()==ZombiesNpcGraph.Match.ALL?"全部满足":"任一满足")+"）："+String.join("；",details);
        }}
        long now=level().getGameTime();if(now-sequence.lastNotice>=40||!text.equals(sequence.notice)){actor.sendSystemMessage(Component.literal(text));sequence.lastNotice=now;sequence.notice=text;}
    }
    private boolean condition(ZombiesNpcGraph.Condition condition, ServerPlayer actor) {
        return condition.evaluate(test -> switch (test.kind()) {
            case WAVE -> map.npcWave() >= test.value();
            case BARRIER -> map.npcBarrierOpen(test.value());
            case ITEM_ROOM -> map.npcPlayers().stream().anyMatch(p -> ZombiesNpcInventory.contains(p, test.item(), test.count()));
            case ITEM_ACTOR -> actor != null && ZombiesNpcInventory.contains(actor, test.item(), test.count());
            case RULE_DONE -> completed.contains(test.reference());
            case NPC_ALIVE -> !absent.contains(test.reference()) && entities.containsKey(test.reference()) && entities.get(test.reference()).storyAlive();
            case NPC_STATE -> test.reference().startsWith("actor:") ? com.cdp.codpattern.app.zombies.campaign.CampaignRuntime.actorState(map,test.reference().substring(6)).equals(test.item()) : test.item().equals(campaignActorStates().get(test.reference()));
            case CAMPAIGN_STATE -> com.cdp.codpattern.app.zombies.campaign.CampaignRuntime.state(map,test.reference(),test.item());
            case CAMPAIGN_ITEM -> com.cdp.codpattern.app.zombies.campaign.CampaignRuntime.item(map,actor,test.reference(),test.count());
        });
    }

    private void advanceGraph(Sequence sequence, long now) {
        // Graphs are acyclic and bounded on load. This budget also guards future interpreter changes.
        for (int steps = 0; steps < 256; steps++) {
            var node = sequence.graphNodes.get(sequence.cursor);
            String campaignNode=com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.key(map,sequence.npc.id(),sequence.rule.id(),node.id());
            if(!com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.ready(map,campaignNode,sequence.actor)){if(node.type()==ZombiesNpcGraph.Type.ENTRY){sequences.remove(sequence.npc.id());releaseUnusedChunks();}else sequence.due=now+20;return;}
            String next = node.next();
            String signalPort="done";
            switch (node.type()) {
                case END -> {
                    campaignReached(sequence,node,"done");
                    if (node.complete()) completed.add(sequence.npc.id() + "." + sequence.rule.id());
                    sequences.remove(sequence.npc.id()); releaseUnusedChunks(); return;
                }
                case INTERACT -> {
                    if(!sequence.nodeStarted){sequence.nodeStarted=true;sequence.armedAt=now;sequence.interactionReceived=false;}
                    if(!sequence.interactionReceived)return;
                }
                case CHOICE -> {
                    if(!sequence.nodeStarted){sequence.nodeStarted=true;openDialogue(sequence,node);}
                    else if(node.teamVote()&&sequence.voteQueued&&!com.cdp.codpattern.app.zombies.campaign.CampaignVotes.active(map))openDialogue(sequence,node);
                    else if(sequence.view!=null && now>=sequence.refreshAt){
                        sequence.refreshAt=now+20;
                        if(!visibleOptions(sequence,node).equals(sequence.view.options()))openDialogue(sequence,node);
                    }
                    return;
                }
                case ENTRY -> { }
                case BRANCH -> {boolean passed=condition(node.condition(),sequence.actor);next=passed?node.next():node.onFalse();signalPort=passed?"true":"false";}
                case AWAIT -> {
                    if (!condition(node.condition(), sequence.actor)) { sequence.due = now + 20; if(sequence.notice.isEmpty())reportPending(sequence.actor,sequence); return; }
                }
                case WAIT -> {
                    if (!sequence.nodeStarted) {
                        sequence.nodeStarted = true;
                        sequence.due = now + ZombiesNpcConfig.intervalTicks(node.seconds());
                        if (sequence.due > now) return;
                    }
                }
                case ACTION -> {
                    if(sequence.actionCompleted)break;
                    var action = node.action();
                    if (!sequence.nodeStarted) {
                        sequence.nodeStarted = true;
                        double seconds = action.delaySeconds() != null ? action.delaySeconds()
                                : sequence.executedAction ? sequence.rule.actionIntervalSeconds() : 0;
                        sequence.due = now + ZombiesNpcConfig.intervalTicks(seconds);
                        if (sequence.due > now) return;
                    }
                    String target = action.target() == null ? sequence.npc.id() : action.target();
                    if(action.kind()==ZombiesNpcConfig.Kind.MAP_EVENT&&!com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.ready(map,com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.mapEventKey(map,action.text()),sequence.actor)){sequence.due=now+20;return;}
                    if (action.kind() == ZombiesNpcConfig.Kind.DIALOGUE) {
                        String[] lines = action.text().split("\\n", -1);
                        int interval = ZombiesNpcConfig.intervalTicks(action.dialogueIntervalSeconds() == null
                                ? sequence.npc.dialogueIntervalSeconds() : action.dialogueIntervalSeconds());
                        while (sequence.line < lines.length) {
                            say(target, lines[sequence.line++]);
                            if (sequence.line < lines.length && interval > 0) { sequence.due = now + interval; return; }
                        }
                    } else if(!com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.boundItemAction(map,sequence.npc.id(),sequence.rule.id(),node.id(),action.kind(),sequence.actor))executeAction(action, target, sequence.actor);
                    sequence.executedAction = true; sequence.blockedMessage = "";
                    sequence.actionCompleted=true;
                }
            }
            campaignReached(sequence,node,signalPort);
            if(next.isBlank()&&node.externalPorts().contains(signalPort)){completed.add(sequence.npc.id()+"."+sequence.rule.id());sequences.remove(sequence.npc.id());releaseUnusedChunks();return;}
            if(next.equals(sequence.rule.graph().entry().id())) {
                sequence.cursor=next;sequence.nodeStarted=false;sequence.line=0;sequence.segment=0;sequence.executedAction=false;
                if(sequence.rule.trigger()==ZombiesNpcConfig.Trigger.INTERACT){sequences.remove(sequence.npc.id());releaseUnusedChunks();}
                else sequence.due=now+20;
                return;
            }
            sequence.cursor = next; sequence.nodeStarted = false;sequence.actionCompleted=false; sequence.line = 0; sequence.segment=0;sequence.notice="";
        }
        throw new IllegalStateException("NPC graph execution budget exceeded");
    }

    private void campaignReached(Sequence sequence,ZombiesNpcGraph.Node node,String port){com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.reached(map,sequence.npc.id(),sequence.rule.id(),node.id(),port,sequence.actor);}

    private boolean canConverse(Sequence s) {
        var entity=entities.get(s.npc.id());
        return !preview && map.currentPhase().isRoundRunning() && s.actor!=null && !s.actor.isRemoved()
                && s.actor.level()==level() && map.isAliveSurvivor(s.actor.getUUID())
                && entity!=null && !entity.isRemoved() && entity.storyAlive() && s.actor.distanceToSqr(entity)<=36;
    }
    private void closeDialogue(Sequence s) {
        if(s.view==null)return;
        ZombiesNpcDialogueNetwork.send(s.actor,new ZombiesNpcDialogueNetwork.View(s.view.token(),false,0,Component.empty(),Component.empty(),List.of()));
        s.view=null;
    }
    private void openDialogue(Sequence s,ZombiesNpcGraph.Node node) {
        if(!canConverse(s))return;
        if(node.teamVote()&&s.segment>=node.segments().size()){
            closeDialogue(s);
            s.voteQueued=com.cdp.codpattern.app.zombies.campaign.CampaignVotes.active(map);
            if(!s.voteQueued)com.cdp.codpattern.app.zombies.campaign.CampaignVotes.open(map,node.text(),visibleOptions(s,node).stream().map(o->new com.cdp.codpattern.app.zombies.campaign.CampaignVotes.Option(o.id(),o.text())).toList(),option->{
                if(!sequences.containsValue(s)||!map.currentPhase().isRoundRunning())return;
                var chosen=node.options().stream().filter(o->o.id().equals(option)).findFirst().orElseThrow();
                s.actor=map.npcPlayers().stream().filter(p->map.isAliveSurvivor(p.getUUID())&&com.cdp.codpattern.app.zombies.campaign.CampaignVotes.connected(p)).findFirst().orElse(s.actor);
                if(chosen.condition()!=null&&!condition(chosen.condition(),s.actor)){s.nodeStarted=false;return;}
                try{if(!com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.ready(map,com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.key(map,s.npc.id(),s.rule.id(),node.id()),s.actor))throw new IllegalArgumentException("跨关前置条件尚未满足");campaignReached(s,node,chosen.id());}catch(IllegalArgumentException blocked){s.nodeStarted=false;s.voteQueued=false;if(s.actor!=null)s.actor.sendSystemMessage(Component.literal(blocked.getMessage()));return;}
                if(chosen.next().isBlank()&&node.externalPorts().contains(chosen.id())){completed.add(s.npc.id()+"."+s.rule.id());sequences.remove(s.npc.id());releaseUnusedChunks();return;}
                s.cursor=chosen.next();s.nodeStarted=chosen.closeOnSelect()||chosen.next().equals(node.id());s.line=0;s.segment=0;s.due=level().getGameTime();
                if(chosen.next().equals(s.rule.graph().entry().id())){sequences.remove(s.npc.id());releaseUnusedChunks();}
            });return;
        }
        for(var runtime:ACTIVE)for(var other:runtime.sequences.values())if(other!=s && other.actor!=null && other.actor.getUUID().equals(s.actor.getUUID()))runtime.closeDialogue(other);
        var segment=s.segment<node.segments().size()?node.segments().get(s.segment):null;
        String chosenSpeaker=segment==null?node.speaker():segment.speaker();
        String speaker=chosenSpeaker.isBlank()?s.npc.id():chosenSpeaker;var entity=entities.get(speaker);
        var name=Component.literal(entity.chatName()).withStyle(style->style.withColor(net.minecraft.network.chat.TextColor.parseColor(entity.nameColor())));
        var text=Component.literal(segment==null?node.text():segment.text()).withStyle(style->style.withColor(net.minecraft.network.chat.TextColor.parseColor(entity.textColor())));
        var options=visibleOptions(s,node);
        s.refreshAt=level().getGameTime()+20;
        s.view=new ZombiesNpcDialogueNetwork.View(UUID.randomUUID(),true,entity.getId(),name,text,options);
        ZombiesNpcDialogueNetwork.send(s.actor,s.view);
    }
    private List<ZombiesNpcDialogueNetwork.Answer> visibleOptions(Sequence s,ZombiesNpcGraph.Node node) {
        if(s.segment<node.segments().size())return List.of(new ZombiesNpcDialogueNetwork.Answer("segment_next",node.segments().get(s.segment).reply()));
        return node.options().stream().filter(o->o.condition()==null||condition(o.condition(),s.actor))
                .map(o->new ZombiesNpcDialogueNetwork.Answer(o.id(),o.text())).toList();
    }
    /** Snapshot for diagnostics and tests; no mutable sequence state is exposed. */
    public ZombiesNpcDialogueNetwork.View dialogue(ServerPlayer player) {
        return sequences.values().stream().filter(s->s.actor!=null&&s.actor.getUUID().equals(player.getUUID())&&s.view!=null).map(s->s.view).findFirst().orElse(null);
    }
    public static boolean selectDialogue(ServerPlayer player,UUID token,String option) {
        for(var runtime:List.copyOf(ACTIVE))for(var s:List.copyOf(runtime.sequences.values())) {
            if(s.view==null||!s.view.token().equals(token)||s.actor==null||!s.actor.getUUID().equals(player.getUUID()))continue;
            if(!runtime.canConverse(s)){runtime.closeDialogue(s);return false;}
            if(option.isEmpty()){runtime.closeDialogue(s);return true;}
            var node=s.graphNodes.get(s.cursor);
            if(s.segment<node.segments().size()){
                if(!option.equals("segment_next")||s.view.options().stream().noneMatch(o->o.id().equals(option)))return false;
                s.segment++;runtime.openDialogue(s,node);return true;
            }
            var selected=node.options().stream().filter(o->o.id().equals(option)).findFirst().orElse(null);
            // The option must have been offered AND still be eligible; old or forged packets cannot run a branch.
            if(selected==null||s.view.options().stream().noneMatch(o->o.id().equals(option))
                    || selected.condition()!=null&&!runtime.condition(selected.condition(),player)) {
                runtime.openDialogue(s,node);return false;
            }
            try{if(!com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.ready(runtime.map,com.cdp.codpattern.app.zombies.campaign.CampaignCanvasRuntime.key(runtime.map,s.npc.id(),s.rule.id(),node.id()),player))return false;runtime.campaignReached(s,node,selected.id());}catch(IllegalArgumentException blocked){player.sendSystemMessage(Component.literal(blocked.getMessage()));return false;}
            runtime.closeDialogue(s);
            if(selected.next().isBlank()&&node.externalPorts().contains(selected.id())){runtime.completed.add(s.npc.id()+"."+s.rule.id());runtime.sequences.remove(s.npc.id());runtime.releaseUnusedChunks();return true;}
            if(selected.next().equals(s.rule.graph().entry().id())) {
                runtime.sequences.remove(s.npc.id());runtime.releaseUnusedChunks();return true;
            }
            boolean waitForInteraction=selected.closeOnSelect()||selected.next().equals(node.id());
            s.cursor=selected.next();s.nodeStarted=waitForInteraction;s.interactionReceived=false;s.line=0;s.segment=0;s.notice="";s.due=runtime.level().getGameTime();
            if(waitForInteraction)return true;
            runtime.advance(s);return true;
        }
        return false;
    }

    private void executeAction(ZombiesNpcConfig.Action action, String target, ServerPlayer actor) {
        switch (action.kind()) {
            case TAKE_ITEM, GIVE_ITEM -> {
                if (actor == null) throw new IllegalStateException("Item action has no interaction owner");
                ZombiesNpcInventory.commit(actor, ZombiesNpcInventory.plan(actor, List.of(action)));
                actor.sendSystemMessage(action.kind()==ZombiesNpcConfig.Kind.GIVE_ITEM?ZombiesNpcInventory.receivedMessage(action.item(),action.count()):Component.translatable("npc.item.delivered",ZombiesNpcInventory.parse(action.item()).getHoverName(),action.count()));
            }
            case NPC -> {
                if (action.appearance() != null) {entities.get(target).apply(action.appearance());if(action.appearance().present()!=null)setPresent(target,action.appearance().present());}
                if (action.dialogue() != null) dialogues.put(target, action.dialogue());
            }
            case OPEN_BARRIER -> {
                map.validateNpcBarrierOpens(List.of(action.barrierGroup()));
                map.openNpcBarrier(action.barrierGroup());
            }
            case SET_BLOCK -> placeBlocks(action.blockPlacements());
            case MAP_EVENT -> map.scenarioRuntime().trigger(action.text());
            case CAMPAIGN -> com.cdp.codpattern.app.zombies.campaign.CampaignRuntime.event(map,action.text(),actor);
            default -> throw new IllegalStateException("Unexpected NPC action");
        }
    }

    public boolean isRuleComplete(String key){return completed.contains(key);}
    public void validateMapBlocks(List<ZombiesNpcConfig.BlockPlacement> placements){
        // Reuse the same map/device boundaries and static-block policy as NPC changes, in bounded batches.
        for(int i=0;i<placements.size();i+=256){var batch=placements.subList(i,Math.min(i+256,placements.size()));if(batch.isEmpty())continue;
            var action=new ZombiesNpcConfig.Action(ZombiesNpcConfig.Kind.SET_BLOCK,null,null,null,null,0,null,null,0,null,null,null,batch);
            var npc=new ZombiesNpcConfig.Npc("event_validation",new ZombiesNpcConfig.Appearance("",null,null,true,batch.get(0).position()),"",List.of(new ZombiesNpcConfig.Rule("event",ZombiesNpcConfig.Trigger.AUTO,0,List.of(),false,List.of(),List.of(action))));
            validate(new ZombiesNpcConfig(1,List.of(npc)));
            for(var cell:batch){var pos=blockPos(cell.position());requireReplaceableStoryCell(pos);}
        }
    }
    private void requireReplaceableStoryCell(BlockPos pos){
        try {requireStableBlock(level().getBlockState(pos));}
        catch(IllegalArgumentException e){throw new IllegalArgumentException("目标区域含暂不支持替换的方块 " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level().getBlockState(pos).getBlock()) + "，位置 " + pos.toShortString(),e);}
    }
    public boolean debugEnabled(){return config.debug();}
    public void applyMapBlocks(List<ZombiesNpcConfig.BlockPlacement> placements){validateMapBlocks(placements);placeBlocks(placements);}
    private void placeBlocks(List<ZombiesNpcConfig.BlockPlacement> placements) {
        Map<BlockPos, BlockState> changes = new LinkedHashMap<>();
        for (var placement : placements) {
            BlockPos pos = blockPos(placement.position());
            level().getChunk(pos);
            requireReplaceableStoryCell(pos);
            changes.put(pos, parseBlock(placement.block()));
        }
        Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        ZombiesNpcBlockJournal.get(level()).captureAll(level(), map.getMapName(), changes.keySet());
        try {
            for (var change : changes.entrySet()) {
                BlockPos pos = change.getKey();
                before.put(pos, level().getBlockState(pos));
                if (!level().setBlock(pos, change.getValue(), 18) && !level().getBlockState(pos).equals(change.getValue())) {
                    throw new IllegalStateException("Cannot place NPC block " + pos);
                }
                NavigationWorldChanges.blockChanged(level(), pos, "npc-action");
            }
        } catch (RuntimeException failure) {
            before.forEach((pos, state) -> { level().removeBlockEntity(pos); level().setBlock(pos, state, 18); });
            throw failure;
        }
    }

    private static final class Sequence {
        final ZombiesNpcConfig.Npc npc;
        final ZombiesNpcConfig.Rule rule;
        final List<ZombiesNpcConfig.Action> actions;
        ServerPlayer actor;
        int index;
        int line;
        int segment;
        long due;
        String blockedMessage = "";
        String notice="";long lastNotice;
        Map<String, ZombiesNpcGraph.Node> graphNodes;
        String cursor;
        boolean nodeStarted, executedAction, interactionReceived, voteQueued, actionCompleted;
        long armedAt, refreshAt;
        ZombiesNpcDialogueNetwork.View view;
        Sequence(ZombiesNpcConfig.Npc npc, ZombiesNpcConfig.Rule rule, ServerPlayer actor, List<ZombiesNpcConfig.Action> actions) {
            this.npc = npc; this.rule = rule; this.actor = actor; this.actions = actions;
            if (rule != null && rule.graph() != null) {
                graphNodes = new HashMap<>(); rule.graph().nodes().forEach(node -> graphNodes.put(node.id(), node));
                cursor = rule.graph().entry().id();
            }
        }
    }

    private void say(String id, String text) {
        var entity = entities.get(id);
        String name = entity == null ? id : entity.chatName();
        var nameColor = net.minecraft.network.chat.TextColor.parseColor(entity == null ? "#FFFFFF" : entity.nameColor());
        var textColor = net.minecraft.network.chat.TextColor.parseColor(entity == null ? "#FFFFFF" : entity.textColor());
        map.sendNpcDialogue(Component.literal("[" + name + "] ").withStyle(style -> style.withColor(nameColor))
                .append(Component.literal(text).withStyle(style -> style.withColor(textColor))));
    }

    public void reset() {
        com.cdp.codpattern.app.zombies.campaign.CampaignVotes.clear(map);
        ACTIVE.remove(this);
        for(var sequence:sequences.values())closeDialogue(sequence);
        entities.values().forEach(net.minecraft.world.entity.Entity::discard);
        entities.clear();absent.clear();published.clear();staging=false;
        dialogues.clear();
        sequences.clear();
        if (level() != null) {
            ZombiesNpcBlockJournal.get(level()).restore(level(), map.getMapName());
            for (var chunk : chunks) level().getChunkSource().removeRegionTicket(NPC_TICKET, chunk, 2, map.getMapName());
        }
        chunks.clear();
        completed.clear();
        lastInteraction.clear();
        config = ZombiesNpcConfig.empty();
        preview = false;
    }

    static void cleanupDetached(net.minecraft.server.MinecraftServer server, boolean stopping) {
        if (ACTIVE.isEmpty()) return;
        var registered = stopping ? List.of() : com.cdp.codpattern.compat.fpsmatch.map.FpsMatchMapRegistry.listMaps(
                com.cdp.codpattern.app.match.BuiltInGameModes.ZOMBIES);
        for (var runtime : List.copyOf(ACTIVE)) {
            if (runtime.level().getServer() == server
                    && (stopping || registered.stream().noneMatch(room -> room == runtime.map))) runtime.reset();
        }
    }
}
