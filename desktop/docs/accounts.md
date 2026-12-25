# Setting Up Accounts

Maillet reads your mail over **IMAP**, the standard protocol nearly every mail provider offers. Each account keeps one connection open and waits for the server to report new mail (IMAP IDLE). Codes therefore appear within a second or two, without polling.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="images/accounts-dark.png">
  <img src="images/accounts-light.png" width="600" alt="Account list with three connected mailboxes and their status">
</picture>

## Adding an Account

Open **Settings → Accounts → + Add account**. Pick your **mail service** or just type your address: Maillet finds the service by its domain (the search runs on your computer, the address is not sent anywhere) and fills in servers, ports, encryption, the login-name rule and the archive folder. For services that need an app password it shows the note and a link to create one. Choose *Other provider* to enter everything by hand. The list of services is shared with Maillet Android and kept in the [Data repository](https://github.com/bespex/Data/tree/main/mail-providers); Maillet ships a copy and fetches the newest one at start.

The fields:

| Field | What to enter |
|---|---|
| **Display name** | Shown in the popup and the account list, e.g. *Gmail* or *Work*. |
| **Mailbox** | The folder to watch, usually `INBOX`. |
| **IMAP server**, **Port** | From your provider, see the [table below](#common-providers). |
| **Encryption** | *SSL/TLS* (port 993) for almost every provider. *STARTTLS* (port 143) is for the few servers that ask for it. |
| **Accept self-signed certificate** | Only for a mail server of your own with such a certificate. Leave it off otherwise. |
| **Username** | Usually your full email address. |
| **SMTP server**, **Port**, **Encryption**, **SMTP username** | For sending mail. Filled from the list; always encrypted (SSL/TLS or STARTTLS). The username is only needed if it differs from the one above; the password is the same. Accounts set up earlier get the server suggested from the list when you open them. |
| **Sender address** | The address your mails are sent from. Only needed if the username is not an address. |
| **Password** | Your mail password or an *app password* (see below). It's stored in the system keyring. |

**Test connection** logs in and opens the mailbox before you save, reports how many mails it contains and, if an SMTP server is set, signs in there too. After saving, the account card shows the connection status.

### Tag

Every account gets a **tag** derived from its name, e.g. `gmail`. Rules use it to say which accounts check them, see [Rules](rules.md#which-accounts-check-a-rule). The tag stays the same when you rename the account. If you change the tag itself under **Tag → Rename**, all rules follow.

### Watching more than one folder

An account watches exactly one folder. If your provider or a server-side filter moves login mails to another folder, add the same mailbox a second time with that folder under **Mailbox**.

## Common Providers

The list of services (mailbox.org, Posteo, Fastmail, Gmail, Yahoo, GMX, WEB.DE, T-Online, IONOS, Strato) is in the [Data repository](https://github.com/bespex/Data/tree/main/mail-providers) and is what *Add account* uses. Many providers don't allow IMAP with your normal password. They require an **app password**: a separate password you create in the provider's security settings, usually only after turning on two-factor authentication. Maillet shows the note and the link for each service.

**Gmail** takes two steps: turn on [2-Step Verification](https://support.google.com/accounts/answer/185839), then create an [app password](https://myaccount.google.com/apppasswords). Changing your Google password revokes all app passwords, so you need a new one afterwards.

**Not supported:** Outlook.com, Hotmail and Microsoft 365. Microsoft only allows its own sign-in for registered apps, no password for mail programs. Accounts set up with Maillet 0.10 or earlier show a note and can be removed; the mail itself stays at Microsoft.

Providers change their settings now and then. If a connection fails, check your provider's help page for the current settings.

### Company mail servers

Ask your IT department for the IMAP server and port. If the server uses a certificate from an internal certificate authority, install that CA in the system trust store (`/usr/local/share/ca-certificates/`, then `sudo update-ca-certificates`). Prefer that over *Accept self-signed certificate*.

## Connection Problems

The account card shows the last status, e.g. *Connected – watching INBOX* or an error. Errors also appear as a desktop notification. After a lost connection, Maillet reconnects on its own with growing pauses (5 seconds up to 5 minutes). **Reconnect all** and *Check now* in the tray menu retry immediately.

| Message | Cause and fix |
|---|---|
| Login failed for … | Wrong password, or the provider requires an [app password](#common-providers). For GMX and WEB.DE, check that IMAP access is enabled. |
| Login OK, but mailbox '…' not found / Failed to select mailbox | The folder name under **Mailbox** doesn't exist. Some providers treat folder names as case-sensitive. |
| No password stored – edit the account and enter it | The keyring holds no password for this account, e.g. after moving to a new computer. Edit the account and enter the password again. |
| Waiting for the keyring to be unlocked … | The keyring was locked when Maillet started, e.g. because the secret service restarted. Maillet doesn't ask for the keyring password itself; it starts as soon as the keyring is unlocked, usually by unlocking the screen. |
| TLS handshake failed | Check server and port. For a server of your own with a self-signed certificate, turn on *Accept self-signed certificate*. |
| STARTTLS failed – try SSL/TLS instead | The server expects implicit TLS. Switch the encryption to *SSL/TLS* and the port to 993. |
| Failed to connect / Timeout connecting | Wrong server or port, or a firewall. |
| Server did not respond – connection lost | The connection dropped, e.g. after sleep or a network change. Maillet reconnects on its own. |

**Passwords need a keyring.** Maillet stores passwords via the Secret Service, provided by GNOME Keyring or KWallet. Most desktops run one. On minimal setups, install `gnome-keyring`. Maillet reads the passwords once per start and never asks for the keyring password: while the keyring is locked, it waits.

**More detail:** the *Log* tab, switched to *Technical*, lists connects, wake-ups and errors per account. For timing details, start Maillet from a terminal with `RUST_LOG=maillet=debug maillet`.
