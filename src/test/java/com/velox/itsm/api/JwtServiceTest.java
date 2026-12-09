package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

import io.jsonwebtoken.JwtException;

class JwtServiceTest {

	private static final String TEST_SECRET = "ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=";

	@Test
	void generatesAndParsesUserClaims() {
		JwtService service = new JwtService(TEST_SECRET, 60_000L);
		MobileUserClaims expected = new MobileUserClaims(
				"10473",
				"Developer User",
				"Developer",
				"Velox Solutions Pvt. Ltd.",
				"vspl",
				"Software Developer",
				"Vashi",
				"SOFTWARE DEVELOPMENT",
				"Remote Support",
				Arrays.asList("Home", "PMS"));

		String token = service.generateToken(expected);
		MobileUserClaims actual = service.parseToken(token);

		assertEquals("10473", actual.getUsername());
		assertEquals("Developer", actual.getRole());
		assertEquals("Velox Solutions Pvt. Ltd.", actual.getCompany());
		assertEquals("vspl", actual.getCompanyCode());
		assertEquals("Remote Support", actual.getGroup());
		assertEquals(Arrays.asList("Home", "PMS"), actual.getPermissions());
	}

	@Test
	void rejectsTamperedToken() {
		JwtService service = new JwtService(TEST_SECRET, 60_000L);
		String token = service.generateToken(new MobileUserClaims(
				"10473", "Dev", "Developer", "Velox", "vspl", "Dev", "Vashi", "IT", null));
		String tampered = token.substring(0, token.length() - 2) + "xx";

		assertThrows(JwtException.class, () -> service.parseToken(tampered));
	}

	@Test
	void rejectsExpiredToken() throws InterruptedException {
		JwtService service = new JwtService(TEST_SECRET, 1L);
		String token = service.generateToken(new MobileUserClaims(
				"10473", "Dev", "Developer", "Velox", "vspl", "Dev", "Vashi", "IT", null));
		Thread.sleep(20L);

		assertThrows(JwtException.class, () -> service.parseToken(token));
	}

	@Test
	void generatesMfaTokenAndEnforcesTokenPurpose() {
		JwtService service = new JwtService(TEST_SECRET, 60_000L);
		MobileUserClaims claims = new MobileUserClaims(
				"10473", "Dev", "Developer", "Velox", "vspl", "Dev", "Vashi", "IT",
				Arrays.asList("Home", "PMS"));

		String mfaToken = service.generateMfaToken(claims);
		MobileUserClaims parsedMfa = service.parseMfaToken(mfaToken);
		assertEquals("10473", parsedMfa.getUsername());
		assertEquals("vspl", parsedMfa.getCompanyCode());

		// Access parser rejects MFA token, and MFA parser rejects access token
		assertThrows(IllegalArgumentException.class, () -> service.parseToken(mfaToken));
		String accessToken = service.generateToken(claims);
		assertThrows(IllegalArgumentException.class, () -> service.parseMfaToken(accessToken));
	}
}
