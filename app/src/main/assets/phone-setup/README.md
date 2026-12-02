# Phone setup page

Render `page.html` in the TV's locale. The UI supplies UTF-8 bytes to
`PhoneSetupServer.start` (or `updatePage` for a new discovery snapshot) and
loads `page.css`, `page.js`, and the three `noble/*.js` files once as the
asset map. The server never returns arbitrary assets. Leave
`__PHONE_SETUP_PATH__` unchanged: the server fills it in the two asset URLs
so `/s/<token>` can refer to files under `/s/<token>/` without a redirect.

Replace `{{resource_name}}` with the corresponding localized string. Other
placeholders: `locale_tag` (BCP 47), `direction` (`ltr`/`rtl`), `mode`
(`SetupMode.name`), and `host`, `port`, `prefill_username` (current values in
EDIT only; otherwise empty, with the default HTSP port for full forms).
There is **no** password substitution. HTML-escape every text and attribute
value, including quotes; substitute in one pass so a value containing a
placeholder cannot itself expand.

`discovered_options` is the only markup slot. Use a short list of
`<option value="1" data-host="…" data-port="…">…</option>` entries, each with a
nonempty value, escaped host and label, and numeric port. Leave the slot
empty when there are no results. PASSWORD mode shows only the password.

The submit body is a 12-byte nonce, AES-256-GCM ciphertext, then a 16-byte
tag. The AAD is `tvh-phone-setup-v1:submit:<MODE>:<TOKEN>`. The plaintext
contains UTF-8 fields, each preceded by a two-byte unsigned big-endian byte
count: host, port, username, password, name, or just password in PASSWORD
mode. Do not log the URL, headers or submitted bytes.
