package org.simplepoint.plugin.registry.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.InetAddress;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.registry.api.PluginRegistryException;

class PluginEndpointSafetyGuardTest {

  @Test
  void allowsPublicHttpsEndpointAndNormalizesTrailingSlashes() throws Exception {
    PluginRegistryProperties props = new PluginRegistryProperties();
    InetAddress publicIp = InetAddress.getByAddress("plugins.acme.example", new byte[] {93, (byte) 184, (byte) 216, 34});
    PluginEndpointSafetyGuard guard =
        new PluginEndpointSafetyGuard(props, host -> new InetAddress[] {publicIp});

    assertEquals(
        "https://plugins.acme.example/api",
        guard.validateAndNormalize("https://plugins.acme.example/api///"));
  }

  @Test
  void blocksLoopbackMetadataPrivateRangesDnsRebindingAndPlainHttp() throws Exception {
    PluginRegistryProperties props = new PluginRegistryProperties();
    PluginEndpointSafetyGuard guard =
        new PluginEndpointSafetyGuard(
            props,
            host -> {
              if ("rebind.evil.example".equals(host)) {
                return new InetAddress[] {InetAddress.getByAddress(new byte[] {10, 0, 1, 5})};
              }
              if ("metadata-alias.example".equals(host)) {
                return new InetAddress[] {
                  InetAddress.getByAddress(new byte[] {(byte) 169, (byte) 254, (byte) 169, (byte) 254})
                };
              }
              return InetAddress.getAllByName(host);
            });

    for (String blocked :
        List.of(
            "https://127.0.0.1:8443",
            "https://localhost/plugin",
            "https://api.localhost/plugin",
            "https://169.254.169.254/latest/meta-data",
            "https://[::1]/plugin",
            "https://10.1.2.3/plugin",
            "https://172.16.0.1/plugin",
            "https://192.168.1.50/plugin",
            "https://metadata.google.internal/computeMetadata",
            "https://rebind.evil.example/plugin",
            "https://metadata-alias.example/plugin")) {
      PluginRegistryException ex =
          assertThrows(
              PluginRegistryException.class, () -> guard.validateAndNormalize(blocked), blocked);
      assertEquals("PLUGIN_REMOTE_ENDPOINT_SSRF_BLOCKED", ex.code(), blocked);
    }

    PluginRegistryException httpEx =
        assertThrows(
            PluginRegistryException.class,
            () -> guard.validateAndNormalize("http://plugins.acme.example"));
    assertEquals("PLUGIN_REMOTE_ENDPOINT_HTTPS_REQUIRED", httpEx.code());

    PluginRegistryException userInfoEx =
        assertThrows(
            PluginRegistryException.class,
            () -> guard.validateAndNormalize("https://admin:secret@plugins.acme.example"));
    assertEquals("PLUGIN_REMOTE_ENDPOINT_USERINFO_FORBIDDEN", userInfoEx.code());
  }

  @Test
  void permitsExplicitDevAllowlistedHostWhenConfigured() {
    PluginRegistryProperties props = new PluginRegistryProperties();
    props.setDevAllowedHosts(List.of("localhost", "127.0.0.1"));
    props.setAllowInsecureHttpForDev(true);

    PluginEndpointSafetyGuard guard = new PluginEndpointSafetyGuard(props);
    assertEquals("http://localhost:9099", guard.validateAndNormalize("http://localhost:9099/"));
    assertEquals(
        "http://localhost:4173/mf-manifest.json",
        guard.validateFrontendRemoteEntry("http://localhost:4173/mf-manifest.json"));
  }

  @Test
  void validatesSafeFrontendRemoteEntriesAndRejectsUnsafeSchemesTraversalAndSsrf()
      throws Exception {
    PluginRegistryProperties props = new PluginRegistryProperties();
    InetAddress publicIp =
        InetAddress.getByAddress("cdn.acme.example", new byte[] {93, (byte) 184, (byte) 216, 34});
    PluginEndpointSafetyGuard guard =
        new PluginEndpointSafetyGuard(
            props,
            host -> {
              if ("cdn.acme.example".equals(host)) {
                return new InetAddress[] {publicIp};
              }
              return InetAddress.getAllByName(host);
            });

    assertEquals(
        "/invoice/mf/mf-manifest.json",
        guard.validateFrontendRemoteEntry("/invoice/mf/mf-manifest.json"));
    assertEquals(
        "/plugins/crm/remoteEntry.js?v=1.0.0",
        guard.validateFrontendRemoteEntry("/plugins/crm/remoteEntry.js?v=1.0.0"));
    assertEquals(
        "https://cdn.acme.example/crm/mf-manifest.json",
        guard.validateFrontendRemoteEntry("https://cdn.acme.example/crm/mf-manifest.json"));
    assertEquals("crm_remote-1", guard.validateFrontendRemoteName("crm_remote-1"));
    assertEquals("2.0", guard.validateFrontendMfVersion(null));
    assertEquals(
        "sha384-oqVuAfXRKap7fdgcCY5uykM6+R9GqQ8K/uxy9rx7HNQlGYl1kPzQho1wx4JwY8wC",
        guard.validateFrontendRemoteIntegrity(
            "sha384-oqVuAfXRKap7fdgcCY5uykM6+R9GqQ8K/uxy9rx7HNQlGYl1kPzQho1wx4JwY8wC"));

    for (String badRelativeOrScheme :
        List.of(
            "",
            "/",
            "//evil.example/remoteEntry.js",
            "/plugins/../secret/mf-manifest.json",
            "/plugins/%2e%2e/secret/mf-manifest.json",
            "/plugins/with space/mf-manifest.json",
            "/plugins/line\nbreak/mf-manifest.json",
            "/plugins\\evil/mf-manifest.json",
            "relative/no-leading-slash.js",
            "javascript:alert(1)",
            "data:text/javascript,alert(1)",
            "vbscript:msgbox(1)",
            "file:///etc/passwd",
            "https://cdn.acme.example")) {
      assertThrows(
          PluginRegistryException.class,
          () -> guard.validateFrontendRemoteEntry(badRelativeOrScheme),
          badRelativeOrScheme);
    }

    for (String ssrfRemote :
        List.of(
            "https://127.0.0.1/mf-manifest.json",
            "https://10.0.0.15/remoteEntry.js",
            "https://172.16.1.2/mf-manifest.json",
            "https://192.168.1.10/mf-manifest.json",
            "https://169.254.169.254/latest/meta-data",
            "https://localhost/mf-manifest.json",
            "http://cdn.acme.example/mf-manifest.json")) {
      assertThrows(
          PluginRegistryException.class,
          () -> guard.validateFrontendRemoteEntry(ssrfRemote),
          ssrfRemote);
    }

    for (String badName : List.of("", "1startsWithDigit", "has space", "a", "bad.dot", "a/b")) {
      assertThrows(
          PluginRegistryException.class,
          () -> guard.validateFrontendRemoteName(badName),
          badName);
    }

    assertThrows(
        PluginRegistryException.class,
        () -> guard.validateFrontendRemoteIntegrity("md5-weakhashvalue123456"));
  }

  @Test
  void blocksTrailingDotHostnamesReservedIpv4CidrsAndNat64Addresses() throws Exception {
    PluginRegistryProperties props = new PluginRegistryProperties();
    PluginEndpointSafetyGuard guard =
        new PluginEndpointSafetyGuard(
            props,
            host -> {
              if ("nat64-alias.example".equals(host)) {
                // 64:ff9b::169.254.169.254
                return new InetAddress[] {
                  InetAddress.getByAddress(
                      new byte[] {
                        0x00, 0x64, (byte) 0xFF, (byte) 0x9B,
                        0, 0, 0, 0,
                        0, 0, 0, 0,
                        (byte) 169, (byte) 254, (byte) 169, (byte) 254
                      })
                };
              }
              return InetAddress.getAllByName(host);
            });

    for (String blocked :
        List.of(
            "https://localhost./plugin",
            "https://api.localhost./plugin",
            "https://metadata.google.internal./computeMetadata",
            "https://192.0.0.1/plugin",
            "https://198.18.0.1/plugin",
            "https://198.19.255.254/plugin",
            "https://240.0.0.1/plugin",
            "https://255.255.255.255/plugin",
            "https://[64:ff9b::a9fe:a9fe]/latest/meta-data",
            "https://[64:ff9b:1::10.0.0.1]/plugin",
            "https://nat64-alias.example/plugin")) {
      PluginRegistryException ex =
          assertThrows(
              PluginRegistryException.class, () -> guard.validateAndNormalize(blocked), blocked);
      assertEquals("PLUGIN_REMOTE_ENDPOINT_SSRF_BLOCKED", ex.code(), blocked);
    }

    PluginRegistryException malformedHost =
        assertThrows(
            PluginRegistryException.class,
            () -> guard.validateAndNormalize("https://localhost../plugin"));
    assertEquals("PLUGIN_REMOTE_ENDPOINT_INVALID", malformedHost.code());
  }
}
