# MetroGram: a Telegram client that looks like Windows Phone

I grew up loving Windows Phone. Flat colours, big light type, lower case titles, pages that turn like cards. Nothing on my phone feels like that anymore, so after the launcher I made another thing I was missing: a Telegram client in the same style.

MetroGram is a free (GPL-3.0) and unofficial Telegram client for Android. It talks to Telegram through TDLib, the official library, built from source. No analytics, no network except the Telegram servers. Like the launcher, I test it a lot, because chat apps are not the place for "it works on my phone".

Here is a look at it. All screenshots use the debug demo mode (fake chats, no real account).

## The things you expect

It does what a Telegram client should do. Chats, contacts, groups, channels, secret chats, folders, reactions, replies, spoilers, big emoji, scheduled messages, voice messages, videos that play while they download, two-step verification, multiple accounts, app lock with PIN or fingerprint.

![The chat list](01-chats.png)

The chat list is the classic pivot: **chats**, **contacts**, **settings**, with your Telegram folders as tabs on top (and a "+" to make a new one, change it, share it or delete it). Pinned chats, mute, mentions and unread badges are all there. The text is big on purpose. I wanted to read it without squinting.

![A conversation](02-conversation.png)

Conversations are simple: bubbles with accent colour for your messages, quotes, links, spoilers, and big emoji when you send only emoji.

![The emoji panel](03-emoji-panel.png)

Emoji, stickers, GIFs and text tools live in one panel, with a search at the top.

## The things you won't find in the official app

This is the part I like most. Over time I added things that I kept wishing Telegram had.

**Fraud warnings.** If a stranger writes with the name "Postepay Assistenza" and a link that imitates a bank, MetroGram says so, in red, inside the message. The same if someone copies the name of one of your contacts. Nothing is sent anywhere to check it: it all happens on the phone.

![A fraud warning](04-fraud-warning.png)

**Cleaner links.** Before a link opens, you see the real site, and the tracking parts (`utm_*`, `fbclid`, `gclid`...) are removed. The list is yours: you can add or remove names.

**Dangerous files.** A file called `invoice.pdf.exe` gets a warning before you can open it.

**Ghost mode.** Read messages and listen to voice messages without the other person seeing the read mark. Chats stay unread in your list until you turn it off. Sending a message still tells the other side, because that would be lying otherwise.

![Ghost mode in the settings](06-ghost-mode.png)

**Blur until touched.** Messages (and the last line in the list) are blurred, and a touch shows just one. Good for the train.

![Safety and fraud](07-safety.png)

**Automatic download that makes sense.** You choose Never, Wi-Fi or Always, and the limits are clear: pictures up to 10 MB, videos up to 30 MB, voice, music, GIFs and stickers. And a video plays while it comes down, you don't have to wait.

**Your own API key.** The first time you open the app it asks for the Telegram api_id and api_hash: there is a button that opens my.telegram.org, and another one to paste the two values from the clipboard. Every user has its own key, so one person abusing Telegram can't break the app for everybody else. It takes two minutes, once.

## Finding things in the settings

An app that has this many options needs a way to find them. The settings have a search at the top. Type "invisible" and you find the ghost mode, type "fingerprint" and you find the lock, type "vpn" and you find the proxy. It ignores accents and capitals, and you can write more than one word.

![Search in the settings](05-settings-search.png)

![The settings](08-settings.png)

## Look and feel

Theme (like the phone, dark, light, dark at night), 21 accent colours like the old Windows Phone ones, text size, corners of the bubbles, page transitions (turnstile or flip, or none if you prefer), gestures like shake to cancel a draft, and a page called "Look and gestures" for the small details.

## What is not ready

It is still work in progress. A few honest notes:

- Calls, voice chats and stories are not there. Maybe later, maybe never.
- Animated stickers (TGS) and WEBM ones are shown as emoji for now.
- GIFs in a chat stay still until you touch them.
- I test with a fake Telegram and a demo mode, so some real-world cases surely still hide bugs. If you find one, tell me.

## Try it

The code and the APK are on GitHub: [link to the MetroGram repository].
It needs Android 8.0+. The Windows Phone fans will feel at home, I hope.

If you want to support the work, a coffee on Ko-fi is always welcome, but a bug report is worth more. Meow.
