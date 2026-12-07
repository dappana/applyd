package dev.dappana.applyd.auth;

import java.util.List;

import dev.dappana.applyd.config.AppProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RedirectUriPolicyTest {

	private static AppProperties.OAuth settings(boolean allowLoopback) {
		return new AppProperties.OAuth(null, null, allowLoopback, List.of("https://claude.ai/api/mcp/auth_callback"),
				null);
	}

	@Test
	void allowsOnlyListedUris() {
		RedirectUriPolicy policy = new RedirectUriPolicy(settings(false));

		assertThat(policy.isAllowed("https://claude.ai/api/mcp/auth_callback")).isTrue();
		assertThat(policy.isAllowed("https://claude.ai/api/mcp/auth_callback/../evil")).isFalse();
		assertThat(policy.isAllowed("https://evil.example.com/callback")).isFalse();
		assertThat(policy.isAllowed("http://localhost:6274/oauth/callback")).isFalse();
		assertThat(policy.isAllowed(null)).isFalse();
	}

	@Test
	void optionallyAllowsHttpLoopback() {
		RedirectUriPolicy policy = new RedirectUriPolicy(settings(true));

		assertThat(policy.isAllowed("http://localhost:6274/oauth/callback")).isTrue();
		assertThat(policy.isAllowed("http://127.0.0.1:33418/callback")).isTrue();
		assertThat(policy.isAllowed("http://localhost.evil.com/callback")).isFalse();
		assertThat(policy.isAllowed("https://localhost/callback")).isFalse();
	}

}
