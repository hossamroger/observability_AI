package ae.sharjah.digital.observability.connector;

import ae.sharjah.digital.observability.domain.JourneyDefinition;
import java.util.Arrays;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BigQueryJourneySqlTest {
    @Test void stagesUseBoundParametersAndStrictTemporalOrder() {
        JourneyDefinition definition=new JourneyDefinition("IOS","SESSION",15,
                Arrays.asList("EVENT:payment_initiated","CLASS:ExampleScreen","EVENT:purchase"));
        String sql=BigQueryGa4Connector.journeySql(Collections.singletonList("example.analytics.events_20260101"),definition);
        assertTrue(sql.contains("stream_id=@ios"));
        assertTrue(sql.contains("CAST(session_id AS STRING)"));
        assertTrue(sql.contains("@label0"));
        assertTrue(sql.contains("@label2"));
        assertFalse(sql.contains("payment_initiated"));
        assertFalse(sql.contains("ExampleScreen"));
        assertTrue(sql.contains("t0 < UNIX_MICROS(@end)-@followup_us"));
        assertTrue(sql.contains("e.ts>t0 AND e.ts<=t0+@followup_us"));
        assertTrue(sql.contains("e.ts>t1 AND e.ts<=t0+@followup_us"));
        assertTrue(sql.contains("(t2-t0)/1000.0"));
        assertTrue(sql.contains("COUNTIF(user_pseudo_id IS NOT NULL AND correlation_id IS NOT NULL)"));
    }
    @Test void transactionModeUsesTransactionKeyAndRequiresEvents() {
        JourneyDefinition definition=new JourneyDefinition("IOS","TRANSACTION",5,
                Arrays.asList("EVENT:payment_initiated","EVENT:purchase"));
        assertTrue(BigQueryJourneySql.append(definition).contains("transaction_id AS correlation_id"));
        assertThrows(IllegalArgumentException.class,()->new JourneyDefinition("IOS","TRANSACTION",5,
                Arrays.asList("EVENT:payment_initiated","SCREEN:home_page")));
    }
    @Test void rejectsInvalidStagesAndPlatforms() {
        assertThrows(IllegalArgumentException.class,()->new JourneyDefinition("BACKEND","SESSION",5,
                Arrays.asList("EVENT:login","EVENT:purchase")));
        assertThrows(IllegalArgumentException.class,()->new JourneyDefinition("WEB","SESSION",5,
                Arrays.asList("EVENT:login","SCREEN:home_page")));
        assertThrows(IllegalArgumentException.class,()->new JourneyDefinition("IOS","SESSION",5,
                Arrays.asList("EVENT:login","EVENT:x' OR 1=1")));
        assertThrows(IllegalArgumentException.class,()->new JourneyDefinition("IOS","SESSION",5,
                Collections.singletonList("EVENT:login")));
    }
}
