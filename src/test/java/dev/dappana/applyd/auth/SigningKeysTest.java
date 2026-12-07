package dev.dappana.applyd.auth;

import java.security.KeyPairGenerator;
import java.util.Base64;

import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SigningKeysTest {

	@Test
	void loadsConfiguredKeyWithStableKeyId() throws Exception {
		KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(2048);
		String pkcs8 = Base64.getEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded());

		RSAKey first = SigningKeys.load(pkcs8);
		RSAKey second = SigningKeys.load(pkcs8);

		assertThat(first.isPrivate()).isTrue();
		assertThat(first.getKeyID()).isEqualTo(second.getKeyID());
		assertThat(first.toRSAPublicKey()).isEqualTo(second.toRSAPublicKey());
	}

	@Test
	void generatesTemporaryKeyWhenUnset() {
		assertThat(SigningKeys.load("").isPrivate()).isTrue();
	}

	@Test
	void rejectsInvalidKeys() {
		assertThatThrownBy(() -> SigningKeys.load("bm90IGEga2V5")).hasMessageContaining("PKCS#8");
	}

}
