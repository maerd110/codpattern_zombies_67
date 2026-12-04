package com.cdp.codpattern.app.zombies.campaign;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Legacy milestone labels and state references share a single story fact. */
public final class CampaignMilestones {
    private CampaignMilestones() {}
    public static String legacyId(String tag) {
        return "milestone_"+UUID.nameUUIDFromBytes(tag.getBytes(StandardCharsets.UTF_8)).toString().replace("-","");
    }
    public static List<CampaignDefinition.Entry> definitions(List<CampaignDefinition.Entry> states,CampaignCanvas canvas) {
        var result=new ArrayList<>(states);
        for(var tag:canvas.tags())if(tag.kind()==CampaignCanvas.TagKind.MILESTONE){String id=legacyId(tag.id());
            if(result.stream().noneMatch(s->s.id().equals(id)))result.add(new CampaignDefinition.Entry(id,tag.name(),"从旧重要节点标签保留的剧情记录","","","",tag.id()));
        }
        return List.copyOf(result);
    }
    public static String value(CampaignRuntime.Session session,String id) {
        JsonObject states=CampaignRuntime.object(session.world,"states");
        if(states.has(id))return CampaignRuntime.str(states,id);
        for(var state:session.definition.states())if(state.id().equals(id)&&!state.legacyTag().isBlank()
                &&CampaignRuntime.object(session.world,"milestones").has(state.legacyTag()))return "true";
        return "";
    }
}
