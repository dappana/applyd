package dev.dappana.applyd.auth;

import java.util.Base64;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AesTokenEncryptorTest {

	private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

	@Test
	void roundTripsAndUsesRandomIv() {
		AesTokenEncryptor encryptor = new AesTokenEncryptor(KEY);
		String first = encryptor.encrypt("1//refresh-token");
		String second = encryptor.encrypt("1//refresh-token");

		assertThat(first).isNotEqualTo(second).doesNotContain("refresh-token");
		assertThat(encryptor.decrypt(first)).isEqualTo("1//refresh-token");
		assertThat(encryptor.decrypt(second)).isEqualTo("1//refresh-token");
	}

	@Test
	void rejectsTamperedCiphertext() {
		AesTokenEncryptor encryptor = new AesTokenEncryptor(KEY);
		byte[] data = Base64.getDecoder().decode(encryptor.encrypt("secret"));
		data[data.length - 1] ^= 1;

		assertThatThrownBy(() -> encryptor.decrypt(Base64.getEncoder().encodeToString(data)))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void rejectsDecryptionWithDifferentKey() {
		byte[] other = new byte[32];
		other[0] = 1;
		String encrypted = new AesTokenEncryptor(KEY).encrypt("secret");

		assertThatThrownBy(() -> new AesTokenEncryptor(Base64.getEncoder().encodeToString(other)).decrypt(encrypted))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void requiresA32ByteBase64Key() {
		assertThatThrownBy(() -> new AesTokenEncryptor((String) null)).hasMessageContaining("must be set");
		assertThatThrownBy(() -> new AesTokenEncryptor("not base64!")).hasMessageContaining("Base64");
		assertThatThrownBy(() -> new AesTokenEncryptor(Base64.getEncoder().encodeToString(new byte[16])))
			.hasMessageContaining("32 bytes");
	}

}
