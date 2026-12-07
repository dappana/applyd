package com.example.demo.auth;

/**
 * The user's Google refresh token is missing, expired or revoked; they need to reconnect.
 */
public class GoogleAuthorizationException extends GoogleApiException {

	public static final String RECONNECT_MESSAGE = "Your Google authorization has expired or been revoked. "
			+ "Please disconnect and reconnect the Job Tracker connector to sign in with Google again.";

	public GoogleAuthorizationException(Throwable cause) {
		super(RECONNECT_MESSAGE, cause);
	}

	public GoogleAuthorizationException(String message) {
		super(message);
	}

}
