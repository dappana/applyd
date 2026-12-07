package dev.dappana.applyd.auth;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;

import com.nimbusds.jose.jwk.RSAKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Loads the RSA key used to sign access tokens. A stable key (JWT_SIGNING_KEY) keeps issued tokens valid across
 * restarts and Cloud Run instances. Without one, a temporary key is generated, which is fine for local development.
 */
public final class SigningKeys {

	private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);

	private SigningKeys() {
	}

	/**
	 * @param base64Pkcs8 Base64 of a DER-encoded PKCS#8 RSA private key, e.g. from
	 * {@code openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -outform DER | base64}; may be blank
	 */
	public static RSAKey load(String base64Pkcs8) {
		try {
			KeyPair keyPair;
			if (base64Pkcs8 == null || base64Pkcs8.isBlank()) {
				log.warn("JWT_SIGNING_KEY is not set: using a temporary signing key. Connected clients will have to "
						+ "reconnect after every restart. Set JWT_SIGNING_KEY in production.");
				KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
				generator.initialize(2048);
				keyPair = generator.generateKeyPair();
			}
			else {
				keyPair = fromPkcs8(Base64.getMimeDecoder().decode(base64Pkcs8.trim()));
			}
			RSAPublicKey publicKey = (RSAPublicKey) keyPair.getPublic();
			return new RSAKey.Builder(publicKey).privateKey(keyPair.getPrivate()).keyID(keyId(publicKey)).build();
		}
		catch (GeneralSecurityException | IllegalArgumentException | ClassCastException ex) {
			throw new IllegalStateException("JWT_SIGNING_KEY must be a Base64 DER PKCS#8 RSA private key", ex);
		}
	}

	private static KeyPair fromPkcs8(byte[] der) throws GeneralSecurityException {
		KeyFactory factory = KeyFactory.getInstance("RSA");
		RSAPrivateCrtKey privateKey = (RSAPrivateCrtKey) factory.generatePrivate(new PKCS8EncodedKeySpec(der));
		RSAPublicKey publicKey = (RSAPublicKey) factory
			.generatePublic(new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
		return new KeyPair(publicKey, privateKey);
	}

	/** Stable key id derived from the public key, so it doesn't change between restarts. */
	private static String keyId(RSAPublicKey publicKey) throws GeneralSecurityException {
		byte[] hash = MessageDigest.getInstance("SHA-256").digest(publicKey.getEncoded());
		return Base64.getUrlEncoder().withoutPadding().encodeToString(hash).substring(0, 16);
	}

}
