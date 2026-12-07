package dev.dappana.applyd.auth;

/**
 * A Google API call failed. The message is written for the end user / LLM, since MCP tools surface it verbatim.
 */
public class GoogleApiException extends RuntimeException {

	public GoogleApiException(String message) {
		super(message);
	}

	public GoogleApiException(String message, Throwable cause) {
		super(message, cause);
	}

}
