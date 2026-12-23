import {
  driveCancelSignIn,
  driveSignIn,
  driveSignOut,
  driveStatus,
  errorOf,
  icloudStatus,
  type DriveStatus,
} from "./vault";
import type { IcloudView } from "./sync";

/**
 * The state of Google Drive and iCloud Drive while the person finds a vault there; both download a copy into
 * this Mac's default folder and keep it synced. A new vault needs none of this: it goes in FigLock's own
 * folder and sync is turned on later in Settings (FIG-434).
 */
export class StorageChoice {
  /** `null` until iCloud Drive's state is known. It has no sign-in: only whether it is on. */
  icloud = $state<IcloudView | null>(null);
  /** `null` until Drive's state is known. */
  drive = $state<DriveStatus | null>(null);
  signingIn = $state(false);
  /** A sign-in that failed, in words for the person. */
  signInError = $state("");
  /** Set after signing out: Google could not confirm the access is gone. */
  notRevoked = $state(false);

  async refresh() {
    try {
      this.drive = await driveStatus();
    } catch {
      this.drive = { canSignIn: false, signedIn: false };
    }
    try {
      this.icloud = await icloudStatus();
    } catch {
      this.icloud = { available: false, ready: false, folderExists: false, help: null };
    }
  }

  async signIn() {
    this.signInError = "";
    this.notRevoked = false;
    this.signingIn = true;
    try {
      this.drive = await driveSignIn();
    } catch (e) {
      if (errorOf(e).code !== "sign_in_cancelled") this.signInError = errorOf(e).message;
    } finally {
      this.signingIn = false;
    }
  }

  /** Stop waiting for the Google page. */
  cancelSignIn() {
    return driveCancelSignIn().catch(() => {});
  }

  async signOut() {
    this.signInError = "";
    try {
      this.notRevoked = !(await driveSignOut()).revoked;
    } catch (e) {
      this.signInError = errorOf(e).message;
    }
    await this.refresh();
  }
}
