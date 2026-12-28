# Setting up OneDrive and Google Drive

You do this once for each service. Microsoft and Google want to know which app is asking for your files, and only you
can register your own copy of Harmony. It's easiest on a computer, with the phone next to you.

In Harmony, open **Library › Add › Add cloud album**, pick the service and tap **First-time setup**. The app shows the values
you need, with Copy buttons.

These steps come from the companies' own pages in December 2026. Buttons may have moved since.

## OneDrive (personal Microsoft account)

1. Open <https://portal.azure.com> and sign in. Microsoft may ask you to create a free Azure account first, and may ask
   for a card to check who you are. Registering an app costs nothing, and neither does playing your music. If Microsoft
   offers to upgrade the account to a paid one, say no: Harmony doesn't need it.
2. Search for **App registrations** and choose **New registration**.
3. Name it `Harmony`, choose **Personal accounts only**, leave the redirect address empty and choose **Register**.
4. Open **Authentication**, choose **Add a platform**, then **Android**. Enter the **package name** and **signature
   hash** that Harmony shows, and save.
5. On the **Overview** page, copy the **Application (client) ID**. It isn't a password. Paste it into Harmony and save.
6. Tap **Sign in**. Microsoft's page asks whether Harmony may read your files.

## Google Drive

1. Open <https://console.cloud.google.com/auth/overview/personal> with the Google account that has your music, and
   create a project in **Personal** mode. It only works for your own account, and this can't be changed later.
2. Search for **Google Drive API** and choose **Enable**.
3. Under **Clients**, create a client of type **Android**. Enter the **package name** and **SHA-1 fingerprint** that
   Harmony shows.
4. In Harmony, tap **Continue**, then **Sign in**. There's nothing to paste.

## What Harmony can do afterwards

It can only read files. It can't change, move or delete anything in your drives. **Sign out** in Harmony forgets the
sign-in. To withdraw access completely, remove Harmony at <https://account.microsoft.com/privacy/app-access> or
<https://myaccount.google.com/connections>.
