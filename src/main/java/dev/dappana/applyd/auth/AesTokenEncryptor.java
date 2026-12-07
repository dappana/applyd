package dev.dappana.applyd.auth;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import dev.dappana.applyd.config.AppProperties;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Encrypts Google refresh tokens at rest with AES-256-GCM.
 * <p>
 * Output format: Base64( 12-byte random IV || ciphertext || 16-byte GCM tag ).
 */
@Component
public class AesTokenEncryptor {

	private static final String TRANSFORMATION = "AES/GCM/NoPadding";

	private static final int IV_LENGTH_BYTES = 12;

	private static final int TAG_LENGTH_BITS = 128;

	private final SecretKey key;

	private final SecureRandom random = new SecureRandom();

	@Autowired
	public AesTokenEncryptor(AppProperties properties) {
		this(properties.tokenEncryptionKey());
	}

	AesTokenEncryptor(String base64Key) {
		if (base64Key == null || base64Key.isBlank()) {
			throw new IllegalStateException("TOKEN_ENCRYPTION_KEY must be set (generate one with: openssl rand -base64 32)");
		}
		byte[] keyBytes;
		try {
			keyBytes = Base64.getDecoder().decode(base64Key.trim());
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException("TOKEN_ENCRYPTION_KEY must be valid Base64", ex);
		}
		if (keyBytes.length != 32) {
			throw new IllegalStateException(
					"TOKEN_ENCRYPTION_KEY must decode to exactly 32 bytes (AES-256), but was " + keyBytes.length);
		}
		this.key = new SecretKeySpec(keyBytes, "AES");
	}

	public String encrypt(String plaintext) {
		try {
			byte[] iv = new byte[IV_LENGTH_BYTES];
			random.nextBytes(iv);
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
			byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
			return Base64.getEncoder()
				.encodeToString(ByteBuffer.allocate(iv.length + ciphertext.length).put(iv).put(ciphertext).array());
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Failed to encrypt token", ex);
		}
	}

	public String decrypt(String encrypted) {
		try {
			byte[] data = Base64.getDecoder().decode(encrypted);
			if (data.length <= IV_LENGTH_BYTES) {
				throw new IllegalStateException("Encrypted token is malformed");
			}
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, data, 0, IV_LENGTH_BYTES));
			byte[] plaintext = cipher.doFinal(data, IV_LENGTH_BYTES, data.length - IV_LENGTH_BYTES);
			return new String(plaintext, StandardCharsets.UTF_8);
		}
		catch (GeneralSecurityException | IllegalArgumentException ex) {
			throw new IllegalStateException("Failed to decrypt token (wrong TOKEN_ENCRYPTION_KEY?)", ex);
		}
	}

}
