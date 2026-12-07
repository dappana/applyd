package dev.dappana.applyd.user;

import java.time.Instant;
import java.util.Optional;

import dev.dappana.applyd.auth.AesTokenEncryptor;
import dev.dappana.applyd.auth.GoogleAccessTokenService;
import dev.dappana.applyd.drive.DriveFile;
import dev.dappana.applyd.drive.GoogleDriveService;
import dev.dappana.applyd.sheets.GoogleSheetsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;

/**
 * Creates or refreshes the local user record after a successful Google sign-in. First-time users get a
 * "Applyd" Drive folder containing a "Applyd Applications" Google Sheet.
 */
@Service
public class UserProvisioningService {

	public static final String ROOT_FOLDER_NAME = "Applyd";

	public static final String TRACKER_SHEET_NAME = "Applyd Applications";

	private static final Logger log = LoggerFactory.getLogger(UserProvisioningService.class);

	private final UserRepository users;

	private final AesTokenEncryptor encryptor;

	private final GoogleDriveService drive;

	private final GoogleSheetsService sheets;

	private final GoogleAccessTokenService tokens;

	public UserProvisioningService(UserRepository users, AesTokenEncryptor encryptor, GoogleDriveService drive,
			GoogleSheetsService sheets, GoogleAccessTokenService tokens) {
		this.users = users;
		this.encryptor = encryptor;
		this.drive = drive;
		this.sheets = sheets;
		this.tokens = tokens;
	}

	/**
	 * @param refreshToken may be {@code null} for returning users if Google did not issue a new one
	 */
	public User provision(String googleSub, String email, String accessToken, Instant accessTokenExpiresAt,
			String refreshToken) {
		Optional<User> existing = users.findByGoogleSub(googleSub);
		User user;
		if (existing.isPresent()) {
			user = existing.get();
			user.setEmail(email);
			if (refreshToken != null) {
				user.setEncryptedRefreshToken(encryptor.encrypt(refreshToken));
			}
			user = users.save(user);
		}
		else {
			if (refreshToken == null) {
				throw new IllegalStateException("Google did not return a refresh token. Remove this app's access at "
						+ "https://myaccount.google.com/permissions and sign in again.");
			}
			DriveFile rootFolder = drive.createFolder(accessToken, ROOT_FOLDER_NAME, null);
			DriveFile sheet = drive.createFile(accessToken, TRACKER_SHEET_NAME, GoogleDriveService.SPREADSHEET_MIME_TYPE,
					rootFolder.id());
			sheets.writeHeader(accessToken, sheet.id());
			user = users.save(new User(email, googleSub, encryptor.encrypt(refreshToken), rootFolder.id(), sheet.id()));
			log.info("Provisioned new user {} with root folder {} and tracker sheet {}", user.getId(), rootFolder.id(),
					sheet.id());
		}
		tokens.cache(user.getId(), accessToken, accessTokenExpiresAt);
		return user;
	}

}
