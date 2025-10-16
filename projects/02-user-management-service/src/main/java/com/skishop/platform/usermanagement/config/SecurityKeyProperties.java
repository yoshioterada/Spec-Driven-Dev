package com.skishop.platform.usermanagement.config;

import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "security.keys")
public class SecurityKeyProperties {

    private final VaultProperties vault = new VaultProperties();
    private final KeySetProperties encryption = new KeySetProperties();
    private final KeySetProperties signing = new KeySetProperties();

    public VaultProperties getVault() {
        return vault;
    }

    public KeySetProperties getEncryption() {
        return encryption;
    }

    public KeySetProperties getSigning() {
        return signing;
    }

    public static class VaultProperties {

        private boolean enabled;
        private String url;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }
    }

    public static class KeySetProperties {

        private String activeKeyId;
        private Map<String, String> localKeys = new HashMap<>();

        public String getActiveKeyId() {
            return activeKeyId;
        }

        public void setActiveKeyId(String activeKeyId) {
            this.activeKeyId = activeKeyId;
        }

        public Map<String, String> getLocalKeys() {
            return localKeys;
        }

        public void setLocalKeys(Map<String, String> localKeys) {
            this.localKeys = localKeys;
        }
    }
}
