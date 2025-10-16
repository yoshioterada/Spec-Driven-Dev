package com.skishop.platform.usermanagement.security;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "user-management.security")
public class SecurityProperties {

    private boolean enabled = true;

    private final Basic basic = new Basic();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Basic getBasic() {
        return basic;
    }

    public static class Basic {

        private boolean enabled = true;

        private String username = "admin";

        private String password = "{noop}admin123!";

    private List<String> roles = new ArrayList<>(List.of("ADMIN"));

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public List<String> getRoles() {
            return roles;
        }

        public void setRoles(List<String> roles) {
            this.roles = roles;
        }
    }
}
