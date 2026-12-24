# Publishing a notification

1. Open [Actions → Publish notification](https://github.com/srxnvseid/goodbyedpi-android/actions/workflows/notify.yml) and press **Run workflow**. It also works in a phone browser.
2. Write the title and text in Azerbaijani. English and Russian are optional; without them everyone gets the Azerbaijani text.
3. Optional: a link that opens on tap (`https://` only), and for how many days new readers still see it (3 by default, 30 at most).
4. Press the green **Run workflow** button.

Phones show it at their next check: about 5 to 10 minutes with protection on, 15 minutes or more without it, or when the app is opened. Each phone shows a message once. If notifications are blocked, it appears inside the app.

- A new message replaces the previous one. A phone that was offline sees only the newest.
- To take a message back, run the form with **withdraw**. Phones that still show it remove it at the next check.
- Messages are public: they are stored in the `announcements` branch.
- Versions up to 0.5.0 cannot show these messages.
