# Publishing a notification

1. Open [Actions → Publish notification](https://github.com/srxnvseid/goodbyedpi-android/actions/workflows/notify.yml) and press **Run workflow**. It also works in a phone browser.
2. Write the title and the text. Everyone gets them exactly as written, whatever language the app is in.
3. Press the green **Run workflow** button.

Phones show it at their next check: about 5 to 10 minutes with protection on, 15 minutes or more without it, or when the app is opened. Each phone shows a message once. If notifications are blocked, it appears inside the app.

- A message is shown for 3 days. Tapping it opens the app.
- A new message replaces the previous one. A phone that was offline sees only the newest.
- To take a message back, run the form with both fields empty. Phones that still show it remove it at the next check.
- Messages are public: they are stored in the `announcements` branch.
- Versions up to 0.5.0 cannot show these messages.
