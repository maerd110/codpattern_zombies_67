package com.cdp.codpattern.client.zombies;

import com.cdp.codpattern.app.zombies.npc.*;
import com.cdp.codpattern.client.gui.screen.zombies.deploy.CampaignScreen;
import com.cdp.codpattern.zombiesaddon.ZombiesAddonConstants;
import com.google.gson.*;
import net.minecraft.client.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.glfw.GLFW;
import java.util.*;

@Mod.EventBusSubscriber(modid=ZombiesAddonConstants.MOD_ID,value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.MOD)
public final class CampaignClient {
    public static final KeyMapping HOME=new KeyMapping("key.codpattern.zombies.campaign",GLFW.GLFW_KEY_H,"key.categories.codpattern.zombies");
    public static JsonObject vote=new JsonObject(),room=new JsonObject(),lobby=new JsonObject();
    private static int ticks,pollingAt;
    private static boolean pollDue(int now){return now%20==0&&(polling==null||now-pollingAt>=200);}
    private static UUID polling;
    private static String dismissedVote="",offeredVote="",offeredLobby="",storyContext="";
    private static String voteKey(){return vote.has("token")?vote.get("token").getAsString()+":"+vote.get("round").getAsInt():"";}
    public static void dismissVote(){dismissedVote=voteKey();}
    @SubscribeEvent public static void keys(net.minecraftforge.client.event.RegisterKeyMappingsEvent e){e.register(HOME);}
    public static boolean openHome(){var mc=Minecraft.getInstance();if(mc.player==null||mc.getConnection()==null||mc.screen!=null)return false;var screen=new CampaignScreen(null,false);mc.setScreen(screen);screen.load();return true;}
    public static UUID request(String operation,JsonObject payload){if(List.of("camp_keep","camp_next","camp_end","camp_retry").contains(operation)&&room.has("instance"))payload.add("instance",room.get("instance"));var token=UUID.randomUUID();ZombiesNpcDialogueNetwork.edit(new ZombiesNpcDialogueNetwork.EditorRequest(token,"",operation,payload.toString()));return token;}
    public static void accept(ZombiesNpcDialogueNetwork.EditorReply packet){
        JsonObject data;try{data=JsonParser.parseString(packet.payload()).getAsJsonObject();}catch(Exception e){return;}if(!data.has("campaignPage"))return;
        if(packet.token().equals(polling)||data.has("view")&&data.get("view").getAsString().equals("poll")){if(packet.token().equals(polling))polling=null;if(data.has("error"))return;vote=data.has("vote")?data.getAsJsonObject("vote"):new JsonObject();updateRoomData(data);showRoomPrompts();if(Minecraft.getInstance().screen instanceof CampaignScreen screen)screen.pollUpdated();return;}
        updateRoomData(data);CampaignScreen.accept(packet.token(),data);
    }
    public static void updateRoomData(JsonObject data){String view=data.has("view")?data.get("view").getAsString():"";if(!data.has("room")&&!List.of("home","poll","lobby").contains(view))return;room=data.has("room")?data.getAsJsonObject("room"):new JsonObject();lobby=data.has("lobby")?data.getAsJsonObject("lobby"):new JsonObject();String next=com.cdp.codpattern.app.zombies.campaign.CampaignRuntime.str(room,"roomKey");if(!next.isBlank()){if(!next.equals(com.cdp.codpattern.client.ClientMatchState.roomContextName()))com.cdp.codpattern.client.ClientMatchState.setRoomContext(next);storyContext=next;}else if(!storyContext.isBlank()){if(storyContext.equals(com.cdp.codpattern.client.ClientMatchState.roomContextName()))com.cdp.codpattern.client.ClientMatchState.clearRoomContext();storyContext="";}}
    public static void openRoom(){var mc=Minecraft.getInstance();var screen=new CampaignScreen(null,false);mc.setScreen(screen);screen.loadLobby();}
    public static void showRoomPrompts(){var mc=Minecraft.getInstance();if(mc.screen instanceof com.cdp.codpattern.client.gui.screen.zombies.deploy.ZombiesDeployToolScreen||mc.screen instanceof com.cdp.codpattern.client.gui.screen.zombies.deploy.CampaignCanvasScreen||mc.screen instanceof com.cdp.codpattern.client.gui.screen.zombies.deploy.ZombiesNpcGraphScreen||mc.screen instanceof CampaignScreen screen&&screen.authoring())return;
        if(vote.size()>0&&!voteKey().equals(dismissedVote)&&!voteKey().equals(offeredVote)){offeredVote=voteKey();com.cdp.codpattern.client.gui.overlay.zombies.ZombiesHudOverlay.dismissResult();if(mc.screen instanceof CampaignScreen screen)screen.showVote();else{var screen=new CampaignScreen(null,false);screen.showVote();mc.setScreen(screen);}return;}
        if(lobby.size()>0&&lobby.get("host").getAsBoolean()){String key=lobby.get("instance").getAsString()+":"+lobby.get("hostId").getAsString()+":"+(lobby.has("prompt")?lobby.get("prompt").getAsInt():0);if(!key.equals(offeredLobby)){offeredLobby=key;openRoom();}}
    }
    @Mod.EventBusSubscriber(modid=ZombiesAddonConstants.MOD_ID,value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.FORGE)
    public static final class Events {
        // KeyMapping's shared lookup can route a duplicate binding to another mod. Match our
        // configured key directly as well; opening a screen makes the tick path idempotent.
        @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
        public static void key(net.minecraftforge.client.event.InputEvent.Key e){if(e.getAction()==GLFW.GLFW_PRESS&&e.getKey()==GLFW.GLFW_KEY_ESCAPE)com.cdp.codpattern.client.gui.overlay.zombies.ZombiesHudOverlay.dismissResult();if(e.getAction()==GLFW.GLFW_PRESS&&HOME.matches(e.getKey(),e.getScanCode()))openHome();}
        @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent e){if(e.phase!=net.minecraftforge.event.TickEvent.Phase.END)return;var mc=Minecraft.getInstance();if(mc.player==null||mc.getConnection()==null)return;if(pollDue(++ticks)){pollingAt=ticks;polling=request("camp_poll",new JsonObject());}showRoomPrompts();while(HOME.consumeClick())openHome();}
        @SubscribeEvent public static void roomScreen(net.minecraftforge.client.event.ScreenEvent.Init.Post e){if(!(e.getScreen() instanceof com.cdp.codpattern.client.gui.screen.ModeRoomScreen))return;var screen=e.getScreen();e.addListener(net.minecraft.client.gui.components.Button.builder(net.minecraft.network.chat.Component.literal("战役房间 · 选档 / 转让房主"),b->openRoom()).bounds(Math.max(4,screen.width-224),4,220,20).build());}
        @SubscribeEvent public static void logout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut e){vote=new JsonObject();room=new JsonObject();lobby=new JsonObject();polling=null;ticks=pollingAt=0;dismissedVote=offeredVote=offeredLobby=storyContext="";CampaignScreen.disconnected();com.cdp.codpattern.client.gui.screen.zombies.deploy.CampaignCanvasScreen.disconnected();}
    }
}
