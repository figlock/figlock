import {
  driveCancelSignIn,
  driveSignIn,
  driveSignOut,
  driveStatus,
  errorOf,
  icloudStatus,
  type DriveStatus,
  type Storage,
} from "./vault";
import type { IcloudView } from "./sync";

/** Where the vault comes from when opening one: a folder, the person's Google Drive, or their iCloud Drive. */
export type StorageKind = "folder" | "drive" | "icloud";

/**
 * Where the person finds the vault: a folder that holds it, Google Drive or iCloud Drive, which download a copy
 * into this Mac's default folder and keep it synced. A new vault needs none of this: it goes in FigLock's own
 * folder and sync is turned on later in Settings (FIG-434).
 */
export class StorageChoice {
  kind = $state<StorageKind>("folder");
  folder = $state("");
  /** `null` until iCloud Drive's state is known. It has no sign-in: only whether it is on. */
  icloud = $state<IcloudView | null>(null);
  /** `null` until Drive's state is known. */
  drive = $state<DriveStatus | null>(null);
  signingIn = $state(false);
  /** A sign-in that failed, in words for the person. */
  signInError = $state("");
  /** Set after signing out: Google could not confirm the access is gone. */
  notRevoked = $state(false);

  /** What the commands take. */
  value = $derived<Storage>(
    this.kind === "drive"
      ? { drive: true }
      : this.kind === "icloud"
        ? { icloud: true }
        : { path: this.folder },
  );
  /** Enough is chosen to go on: a folder (or Drive, or iCloud), a sign-in when Drive is used, iCloud Drive on. */
  ready = $derived(
    (this.kind !== "folder" || this.folder !== "") &&
      (this.kind !== "drive" || this.drive?.signedIn === true) &&
      (this.kind !== "icloud" || this.icloud?.ready === true),
  );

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
