package com.example.demo.config;

import java.util.List;

import com.example.demo.auth.GoogleLoginSuccessHandler;
import com.example.demo.auth.PublicClientRefreshTokenSupport;
import com.example.demo.auth.RedirectUriPolicy;
import com.example.demo.user.UserProvisioningService;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationValidator;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.converter.OAuth2ClientRegistrationRegisteredClientConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

/**
 * Three filter chains:
 * <ol>
 * <li>OAuth 2.1 authorization server endpoints (authorize, token, dynamic client registration, metadata).</li>
 * <li>The MCP endpoint, protected by the access tokens issued in (1), plus RFC 9728 resource metadata.</li>
 * <li>Everything else, including Google sign-in, which the authorization server delegates user login to.</li>
 * </ol>
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	private static final String GOOGLE_LOGIN_URL = OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI
			+ "/google";

	@Bean
	@Order(1)
	SecurityFilterChain authorizationServerChain(HttpSecurity http, AppProperties properties,
			AuthorizationServerConfig authorizationServerConfig, RegisteredClientRepository clients,
			AuthorizationServerSettings settings) throws Exception {
		OAuth2AuthorizationServerConfigurer authorizationServer = new OAuth2AuthorizationServerConfigurer();
		RedirectUriPolicy redirectUriPolicy = new RedirectUriPolicy(properties.oauth());

		http.securityMatcher(authorizationServer.getEndpointsMatcher())
			.with(authorizationServer, server -> server
				.clientRegistrationEndpoint(registration -> registration.openRegistrationAllowed(true)
					.authenticationProviders(providers -> providers.forEach(provider -> {
						if (provider instanceof OAuth2ClientRegistrationAuthenticationProvider dcr) {
							configureDynamicRegistration(dcr, redirectUriPolicy, authorizationServerConfig);
						}
					})))
				.clientAuthentication(clientAuth -> clientAuth
					.authenticationConverter(new PublicClientRefreshTokenSupport.Converter())
					.authenticationProvider(new PublicClientRefreshTokenSupport.Provider(clients))))
			// Open dynamic client registration (RFC 7591); redirect URIs are restricted by RedirectUriPolicy.
			.authorizeHttpRequests(authorize -> authorize.requestMatchers(settings.getClientRegistrationEndpoint())
				.permitAll()
				.anyRequest()
				.authenticated())
			.csrf(csrf -> csrf.ignoringRequestMatchers(authorizationServer.getEndpointsMatcher()))
			// Unauthenticated browser hits on /oauth2/authorize go straight to Google sign-in.
			.exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
					new LoginUrlAuthenticationEntryPoint(GOOGLE_LOGIN_URL), new MediaTypeRequestMatcher(MediaType.TEXT_HTML)));
		return http.build();
	}

	@Bean
	@Order(2)
	SecurityFilterChain mcpChain(HttpSecurity http, AppProperties properties) throws Exception {
		http.securityMatcher("/mcp", "/mcp/**", "/.well-known/oauth-protected-resource",
				"/.well-known/oauth-protected-resource/**")
			.authorizeHttpRequests(authorize -> authorize.requestMatchers("/.well-known/**")
				.permitAll()
				.anyRequest()
				.authenticated())
			.oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults())
				.protectedResourceMetadata(metadata -> metadata.protectedResourceMetadataCustomizer(builder -> builder
					.resource(properties.mcpResourceUrl())
					.authorizationServers(servers -> {
						servers.clear();
						servers.add(properties.baseUrl());
					})
					.scopes(scopes -> {
						scopes.clear();
						scopes.add(AuthorizationServerConfig.MCP_SCOPE);
					})
					.bearerMethods(methods -> {
						methods.clear();
						methods.add("header");
					})
					.resourceName("Job & Resume Version Tracker"))))
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.csrf(csrf -> csrf.disable());
		return http.build();
	}

	@Bean
	@Order(3)
	SecurityFilterChain defaultChain(HttpSecurity http, ClientRegistrationRepository clientRegistrations,
			OAuth2AuthorizedClientService authorizedClients, UserProvisioningService provisioning) throws Exception {
		DefaultOAuth2AuthorizationRequestResolver googleRequestResolver = new DefaultOAuth2AuthorizationRequestResolver(
				clientRegistrations, OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI);
		// Ensure Google returns a refresh token every time the user signs in.
		googleRequestResolver.setAuthorizationRequestCustomizer(request -> request.additionalParameters(params -> {
			params.put("access_type", "offline");
			params.put("prompt", "consent");
		}));

		http.authorizeHttpRequests(authorize -> authorize.requestMatchers("/", "/error", "/favicon.ico", "/.well-known/**")
			.permitAll()
			.anyRequest()
			.authenticated())
			.oauth2Login(login -> login
				.authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(googleRequestResolver))
				.successHandler(new GoogleLoginSuccessHandler(authorizedClients, provisioning)));
		return http.build();
	}

	private static void configureDynamicRegistration(OAuth2ClientRegistrationAuthenticationProvider dcr,
			RedirectUriPolicy redirectUriPolicy, AuthorizationServerConfig authorizationServerConfig) {
		// Keep Spring's redirect URI / JWK set checks, add our allow-list, and accept (but ignore) requested
		// scopes: every client is granted the single "mcp" scope below.
		dcr.setAuthenticationValidator(OAuth2ClientRegistrationAuthenticationValidator.DEFAULT_REDIRECT_URI_VALIDATOR
			.andThen(OAuth2ClientRegistrationAuthenticationValidator.DEFAULT_JWK_SET_URI_VALIDATOR)
			.andThen(context -> validateRedirectUris(context, redirectUriPolicy)));

		OAuth2ClientRegistrationRegisteredClientConverter defaultConverter = new OAuth2ClientRegistrationRegisteredClientConverter();
		dcr.setRegisteredClientConverter(registration -> authorizationServerConfig
			.applyPolicy(RegisteredClient.from(defaultConverter.convert(registration)))
			.build());
	}

	private static void validateRedirectUris(OAuth2ClientRegistrationAuthenticationContext context,
			RedirectUriPolicy policy) {
		OAuth2ClientRegistrationAuthenticationToken token = context.getAuthentication();
		List<String> redirectUris = token.getClientRegistration().getRedirectUris();
		if (redirectUris == null || redirectUris.isEmpty()) {
			throw new OAuth2AuthenticationException(
					new OAuth2Error("invalid_redirect_uri", "At least one redirect_uri is required.", null));
		}
		for (String redirectUri : redirectUris) {
			if (!policy.isAllowed(redirectUri)) {
				throw new OAuth2AuthenticationException(new OAuth2Error("invalid_redirect_uri",
						"redirect_uri is not allowed by this server: " + redirectUri, null));
			}
		}
	}

}
