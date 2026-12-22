package org.ntrloc.graph.security.identity.signin;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "graph.auth")
public class AuthProperties {

    private LocalAuthProperties local = new LocalAuthProperties();
    // Ant-style path patterns (e.g. "/webhooks/**") an application built on ntrloc wants open,
    // bypassing SecurityConfig's authenticated-by-default rule. Optional (null when unset); adds to
    // "/login", which is always open.
    private List<String> openPaths;

    public LocalAuthProperties getLocal() {
        return local;
    }

    public void setLocal(LocalAuthProperties local) {
        this.local = local;
    }

    public List<String> getOpenPaths() {
        return openPaths;
    }

    public void setOpenPaths(List<String> openPaths) {
        this.openPaths = openPaths;
    }

    public static class LocalAuthProperties {
        private boolean enabled = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
