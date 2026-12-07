package com.example.demo.config;

import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * Minimal landing page, shown e.g. after signing in directly rather than through ChatGPT or Claude.
 */
@RestController
class HomeController {

	private final AppProperties properties;

	HomeController(AppProperties properties) {
		this.properties = properties;
	}

	@GetMapping(path = "/", produces = MediaType.TEXT_HTML_VALUE)
	String home(@AuthenticationPrincipal OidcUser user) {
		String status = user == null ? "<a href=\"/oauth2/authorization/google\">Sign in with Google</a>"
				: "Signed in as " + HtmlUtils.htmlEscape(String.valueOf(user.getEmail()))
						+ ". Your <b>Job Tracker</b> folder is ready in Google Drive.";
		return """
				<!doctype html><html><head><meta charset="utf-8"><title>Job Tracker MCP</title></head>
				<body style="font-family:system-ui;max-width:40rem;margin:3rem auto;padding:0 1rem">
				<h1>Job &amp; Resume Version Tracker</h1>
				<p>%s</p>
				<p>Add this MCP server URL to ChatGPT or Claude as a custom connector:</p>
				<pre>%s</pre>
				</body></html>
				""".formatted(status, HtmlUtils.htmlEscape(properties.mcpResourceUrl()));
	}

}
