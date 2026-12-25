package tv.nature.home;

import android.app.Application;
import android.content.res.XmlResourceParser;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, application=Application.class)
public class BackupRulesTest {
    @Test public void privateFilesStayLocalAcrossBackupAndDeviceTransfer() throws Exception {
        Map<String, Set<String>> rules = new HashMap<>();
        for (int id : new int[]{R.xml.backup_rules, R.xml.data_extraction_rules}) {
            try (XmlResourceParser xml = RuntimeEnvironment.getApplication().getResources().getXml(id)) {
                String scope = null;
                while (xml.next() != XmlResourceParser.END_DOCUMENT) {
                    if (xml.getEventType() != XmlResourceParser.START_TAG) continue;
                    if ("exclude".equals(xml.getName())) {
                        rules.computeIfAbsent(scope, key -> new HashSet<>()).add(
                                xml.getAttributeValue(null, "domain") + "/" + xml.getAttributeValue(null, "path"));
                    } else {
                        scope = xml.getName();
                    }
                }
            }
        }
        for (String scope : new String[]{"full-backup-content", "cloud-backup", "device-transfer"}) {
            assertNotNull(scope, rules.get(scope));
            for (String entry : new String[]{"file/diagnostics.txt", "sharedpref/media_servers.xml",
                    "sharedpref/usage_stats_v1.xml"}) {
                assertTrue(scope + " " + entry, rules.get(scope).contains(entry));
            }
        }
    }
}
