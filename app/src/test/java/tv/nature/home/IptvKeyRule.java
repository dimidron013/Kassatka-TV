package tv.nature.home;

import org.junit.rules.ExternalResource;

import java.security.KeyStore;

/** Separate in-memory subscription keys per Robolectric test. */
public final class IptvKeyRule extends ExternalResource {
    @Override protected void before() throws Exception {
        KeyStore keys=KeyStore.getInstance("JCEKS");
        keys.load(null,null);
        IptvSecrets.testKeys(keys);
    }

    @Override protected void after() {
        IptvSecrets.testKeys(null);
    }
}
