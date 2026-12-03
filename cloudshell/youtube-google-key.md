# Create your Google key for Trackhop

<walkthrough-tutorial-duration duration="10"></walkthrough-tutorial-duration>

This guide walks you through the free Google key Trackhop's official YouTube route needs. The "app" you
create is **yours**, only you use it, and **nothing here costs money** (no billing account, no credit
card). Use **the Gmail whose YouTube playlists you will sync**, in every step.

Do not run or install anything in the terminal: you only need this panel and the Google pages it opens.

## Step 1: create or pick a project

<walkthrough-project-setup></walkthrough-project-setup>

Choose **Create a new project** (name it `Trackhop`) or pick an existing one, then check the project
name at the top of the console: every next step happens **inside this project**.

Your project ID is <walkthrough-project-id/>.

## Step 2: turn on the YouTube Data API v3

<walkthrough-enable-apis apis="youtube.googleapis.com"></walkthrough-enable-apis>

Press the button above. (If it does not work, open
[the API page](https://console.cloud.google.com/apis/library/youtube.googleapis.com?project={{project-id}})
and press **Enable**.) The YouTube Data API is free: Google gives it a daily quota of 10,000 units
(about 100 searches), with no charge.

## Step 3: the sign-in screen (Google Auth Platform)

Quick way, **Personal mode**: open
[Google's Personal mode page](https://console.cloud.google.com/auth/overview/personal?clientType=desktop&project={{project-id}}),
check the client type is **Desktop app**, accept the terms and press **Continue**. It makes the sign-in
screen and the client in one go, with nothing to verify and no test users. Then go to Step 5. The only
limit: only the Gmail that makes the key can sign in with it.

Long way (a work or school account, several Google accounts on one key, or Personal mode not offered):

1. Open [Google Auth Platform › Overview](https://console.cloud.google.com/auth/overview?project={{project-id}})
   and press **Get started**.
2. **App name**: `Trackhop`. **User support email**: your Gmail. **Audience**: **External**.
   **Contact information**: your Gmail. Agree to the policy, **Continue**, **Create**.

## Step 4: add yourself as a test user

Skip this step if you used Personal mode.

Open [Google Auth Platform › Audience](https://console.cloud.google.com/auth/audience?project={{project-id}}),
scroll to **Test users**, press **+ Add users**, type **your Gmail** and press **Save**.
Without it Google answers "Access blocked: has not completed the Google verification process".

## Step 5: create the client

Skip this step if you used Personal mode (it already made the client): just find **Download JSON** on it.

Open [Clients › Create client](https://console.cloud.google.com/auth/clients/create?project={{project-id}}):

- Trackhop on the phone, or Trackhop Desktop: **Application type** = **Desktop app**.
- Trackhop's Docker server opened from another computer: **Web application**, with the redirect shown on
  the Trackhop page (your server address followed by `/callback`).

Name it anything and press **Create**. Not **Android**, not **iOS**.

## Step 6: bring the key back to Trackhop

In the window that opens press **Download JSON** (Google shows the secret only this once).

In Trackhop open the key screen of YouTube Music (Google API) and press **Import the client file (JSON)**:
the Client ID and the secret fill in by themselves. (Or copy the two values by hand, with no spaces.)
Then press **Save and connect** and pick the same Gmail. Google's pages show your project's name, not
"Trackhop", and "Google hasn't verified this app": press **Continue**, it is your own app.

## Step 7 (optional): stay signed in for good

Skip this step if you used Personal mode. Otherwise Google signs you out every 7 days while the app is in
*Testing*. To stop it, open
[Branding](https://console.cloud.google.com/auth/branding?project={{project-id}}) and fill
**Application home page** `https://trackhop.org`, **Privacy policy** `https://trackhop.org/privacy-policy`
and **Authorized domains** `trackhop.org`, then press **Save**. Then open
[Audience](https://console.cloud.google.com/auth/audience?project={{project-id}}) and press
**Publish app**, then **Confirm**.

## Done

<walkthrough-conclusion-trophy></walkthrough-conclusion-trophy>

You have your key. Every error Google can show, with its fix, is in the
[full guide](https://trackhop.org/guide/youtube-google-key). You can close this panel.
