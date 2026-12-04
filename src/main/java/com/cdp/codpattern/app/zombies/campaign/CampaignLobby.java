package com.cdp.codpattern.app.zombies.campaign;

import com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesMap;
import com.cdp.codpattern.app.zombies.model.ZombiesGamePhase;
import com.google.gson.*;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Waiting-room ownership is separate from a story session and never creates player progress. */
public final class CampaignLobby {
    public static final class Lobby {
        public final UUID instance=UUID.randomUUID();
        public final ZombiesMap map;
        public UUID host;
        public int prompt;
        private final LinkedHashSet<UUID> order=new LinkedHashSet<>();
        Lobby(ZombiesMap map,UUID host){this.map=map;this.host=host;}
    }
    private static final Map<ZombiesMap,Lobby> LOBBIES=new IdentityHashMap<>();
    private static final Map<ZombiesMap,UUID> HOSTS=new WeakHashMap<>();
    private CampaignLobby(){}
    public static Lobby lobby(ZombiesMap map){return LOBBIES.get(map);}
    public static List<String> campaigns(ZombiesMap map){return CampaignStore.definition(map.getServerLevel().getServer()).campaigns().stream().filter(c->c.chapters().stream().anyMatch(ch->ch.map().equals(map.getMapName()))).map(CampaignDefinition.Campaign::id).toList();}
    public static void joined(ZombiesMap map,ServerPlayer player){
        if(player==null||map.currentPhase()!=ZombiesGamePhase.WAITING||CampaignRuntime.session(map)!=null)return;
        try{if(campaigns(map).isEmpty())return;var l=LOBBIES.computeIfAbsent(map,m->new Lobby(map,initialHost(map,player)));for(var p:map.npcPlayers())l.order.add(p.getUUID());l.order.add(player.getUUID());tick(map);HOSTS.put(map,l.host);}
        catch(RuntimeException e){player.sendSystemMessage(net.minecraft.network.chat.Component.literal("战役房间配置无法读取："+e.getMessage()));}
    }
    private static UUID initialHost(ZombiesMap map,ServerPlayer joining){var players=map.npcPlayers().stream().filter(CampaignVotes::connected).map(ServerPlayer::getUUID).toList();var previous=HOSTS.get(map);if(previous!=null&&players.contains(previous))return previous;return players.stream().filter(id->!id.equals(joining.getUUID())).findFirst().orElse(joining.getUUID());}
    public static void tick(ZombiesMap map){var l=lobby(map);if(l==null)return;if((map.currentPhase()!=ZombiesGamePhase.WAITING&&map.currentPhase()!=ZombiesGamePhase.START_VOTE)||CampaignRuntime.session(map)!=null||campaigns(map).isEmpty()){LOBBIES.remove(map);return;}
        var online=map.npcPlayers().stream().filter(CampaignVotes::connected).map(ServerPlayer::getUUID).toList();l.order.removeIf(id->!map.getMapTeams().getJoinedPlayersWithSpec().contains(id));if(l.order.isEmpty()){LOBBIES.remove(map);HOSTS.remove(map);return;}if(!online.contains(l.host))l.host=l.order.stream().filter(online::contains).findFirst().orElse(l.host);
    }
    public static Lobby room(ServerPlayer player){return LOBBIES.values().stream().filter(l->l.map.getServerLevel().getServer()==player.getServer()&&l.map.getMapTeams().getJoinedPlayersWithSpec().contains(player.getUUID())).findFirst().orElse(null);}
    public static boolean requestSelection(ZombiesMap map){var l=lobby(map);if(l==null||CampaignRuntime.session(map)!=null)return false;l.prompt++;map.sendNpcDialogue(net.minecraft.network.chat.Component.literal("请由房主选择本次存档后开局。也可使用房间顶部的选档按钮。"));return true;}
    public static boolean blocksStart(ZombiesMap map){return lobby(map)!=null&&CampaignRuntime.session(map)==null;}
    public static void authorizeLaunch(ServerPlayer player,String campaign){var l=room(player);if(l==null)return;tick(l.map);if(!player.getUUID().equals(l.host))throw new IllegalArgumentException("只有房主可以选择本房间的故事存档");if(!campaigns(l.map).contains(campaign))throw new IllegalArgumentException("所选战役不属于此房间入口");}
    private static Lobby require(ServerPlayer player,String token){var l=room(player);if(l==null||!l.instance.toString().equals(token))throw new IllegalArgumentException("房间已变化，请重新打开房间面板");tick(l.map);if(lobby(l.map)!=l||!l.host.equals(player.getUUID()))throw new IllegalArgumentException("只有当前房主可以操作");return l;}
    public static void launch(ServerPlayer player,JsonObject request){var l=require(player,CampaignRuntime.str(request,"instance"));String save=CampaignRuntime.str(request,"save");if(!save.isBlank()&&!CampaignStore.revision(CampaignStore.get(player.getServer()).save(player.getUUID(),save)).equals(CampaignRuntime.str(request,"revision")))throw new IllegalArgumentException("存档已更新，请重新选择");CampaignRuntime.launch(player,CampaignRuntime.str(request,"campaign"),save,-1);LOBBIES.remove(l.map,l);}
    public static void transfer(ServerPlayer player,String token,UUID target){var s=CampaignRuntime.room(player);if(s!=null){if(!s.instance.toString().equals(token)||!s.host.equals(player.getUUID()))throw new IllegalArgumentException("只有当前房主可以转让");if(CampaignRuntime.online(s).stream().noneMatch(p->p.getUUID().equals(target)))throw new IllegalArgumentException("目标玩家已离开房间");s.host=target;HOSTS.put(s.map,target);s.keep.add(target);s.map.sendNpcDialogue(net.minecraft.network.chat.Component.literal("房主已转让，当前故事路线保持不变。"));return;}
        var l=require(player,token);if(l.map.npcPlayers().stream().noneMatch(p->p.getUUID().equals(target)&&CampaignVotes.connected(p)))throw new IllegalArgumentException("目标玩家已离开房间");l.host=target;HOSTS.put(l.map,target);
    }
    public static JsonObject view(ServerPlayer player){var l=room(player);if(l==null)return new JsonObject();tick(l.map);if(lobby(l.map)!=l)return new JsonObject();var out=new JsonObject();out.addProperty("instance",l.instance.toString());out.addProperty("map",l.map.getMapName());out.addProperty("host",l.host.equals(player.getUUID()));out.addProperty("hostId",l.host.toString());out.addProperty("prompt",l.prompt);out.add("campaigns",CampaignStore.GSON.toJsonTree(campaigns(l.map)));out.add("members",members(l.map,l.host));return out;}
    public static JsonArray members(ZombiesMap map,UUID host){var list=new JsonArray();for(var p:map.npcPlayers())if(CampaignVotes.connected(p)){var row=new JsonObject();row.addProperty("id",p.getUUID().toString());row.addProperty("name",p.getName().getString());row.addProperty("host",p.getUUID().equals(host));list.add(row);}return list;}
    public static void remove(ZombiesMap map){LOBBIES.remove(map);}
    public static void stop(net.minecraft.server.MinecraftServer server){HOSTS.keySet().removeIf(m->m.getServerLevel().getServer()==server);LOBBIES.keySet().removeIf(m->m.getServerLevel().getServer()==server);}
}
