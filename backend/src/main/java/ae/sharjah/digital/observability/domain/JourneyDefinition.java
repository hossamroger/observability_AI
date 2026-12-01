package ae.sharjah.digital.observability.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable, validated report definition. Labels are bound as query parameters, never SQL. */
public final class JourneyDefinition {
    public final String platform;
    public final String correlation;
    public final int followupMinutes;
    public final List<String> stages;

    public JourneyDefinition(String platform,String correlation,int followupMinutes,List<String> stages) {
        if(platform==null||!platform.matches("WEB|ANDROID|IOS")||correlation==null||!correlation.matches("SESSION|TRANSACTION")
                ||(followupMinutes!=5&&followupMinutes!=15&&followupMinutes!=30)
                ||stages==null||stages.size()<2||stages.size()>6)
            throw new IllegalArgumentException("Invalid journey definition");
        for(String stage:stages) {
            if(stage==null||!stage.matches("(EVENT|SCREEN|CLASS):[A-Za-z_][A-Za-z0-9_.$-]{0,63}")
                    ||((platform.equals("WEB")||correlation.equals("TRANSACTION"))&&!stage.startsWith("EVENT:")))
                throw new IllegalArgumentException("Invalid journey stage");
        }
        this.platform=platform;this.correlation=correlation;this.followupMinutes=followupMinutes;
        this.stages=Collections.unmodifiableList(new ArrayList<>(stages));
    }
    public String key() {return platform+"|"+correlation+"|"+followupMinutes+"|"+String.join("|",stages);}
}
