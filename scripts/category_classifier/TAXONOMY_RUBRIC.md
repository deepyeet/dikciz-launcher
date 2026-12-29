# Taxonomy rubric (CL-1)

The classifier answer is one of 40 leaf domains; the owner
sees a projection onto 14 Purpose buckets
(`DikcizTaxonomyAxis.kt` is the source of truth for the
projection; this rubric is the labeling contract).
Label by the primary job the user opens the app to do,
not by audience, technology, vendor, or a secondary
feature. Record at most one acceptable secondary leaf,
only where a reasonable user could file the app there
without being wrong; acceptable secondaries are capped
at 15% of a benchmark set.

## Purpose buckets and leaf domains

| Bucket | Leaf domains |
|---|---|
| Communication | messaging, email, dialer_contacts, video_meetings |
| Social | social_feeds, dating |
| Productivity | notes_tasks, calendar, office_docs_pdf, cloud_storage, browser, general_assistant |
| Reading & Learning | news, books_comics, podcasts, learning_education, translation_reference |
| Media | music_streaming, video_streaming, radio_audio_rec |
| Photos & Camera | camera, photo_gallery_edit |
| Games | games_action_rpg, games_casual_puzzle |
| Finance | banking, payments_wallet, investing_crypto |
| Shopping | retail_marketplace, groceries_deals |
| Food & Dining | food_delivery_dining |
| Travel & Transit | maps_navigation, transit_rideshare, flights_hotels_auto |
| Health & Fitness | fitness_sports, medical_wellness |
| Security & Privacy | password_auth, vpn_adblock |
| Utilities & Control | smart_home_hardware, files_dev_admin, device_tools |

## Boundary rules

1. **payments_wallet is monetary only**: payment, P2P
   transfer, NFC payment, expense/billing wallets.
   Loyalty/barcode card holders (Catima, Stocard) are
   groceries_deals (Shopping). Transit/boarding-pass
   wallets (PassAndroid, FossWallet) are
   transit_rideshare (Travel & Transit), with Finance
   only as an acceptable secondary when the app also
   genuinely holds payment cards. Crypto wallets are
   investing_crypto. F-Droid "Pass Wallet" is never
   mapped by category alone; per-package audit only.
2. **Chat first is messaging**: real-time direct, group
   or server chat (Discord, Slack, Telegram, Signal,
   WhatsApp, Matrix/Element) is messaging
   (Communication); social_feeds is an acceptable
   secondary for community-server hybrids (Discord).
   Public/algorithmic feeds and forums (Reddit,
   Bluesky, Mastodon, Instagram, Lemmy, Pinterest) are
   social_feeds (Social).
3. **browser and general_assistant stay in
   Productivity** (projection parity with shipped
   versions), even though Reading & Learning or
   Utilities & Control are defensible; do not relabel
   to fix the projection.
4. **Encryption is not Finance**: password managers,
   authenticators, PGP/encryption tools are
   password_auth (Security & Privacy) unless the app
   is audited as genuinely monetary (D29-2).
5. **device_tools is not a sink**: weather, clock,
   calculator, keyboard, launcher, wallpaper and
   similar single-purpose system utilities are
   device_tools, but an app with a clear domain above
   takes that domain even if it is a utility in form
   (a file manager is files_dev_admin, a VPN is
   vpn_adblock, a terminal is files_dev_admin).
6. **Games split by play, not theme**: action/RPG/
   shooter/racing/sports/simulation in
   games_action_rpg; casual/puzzle/board/card/word in
   games_casual_puzzle. A game about finance is still
   a game.
7. **Storefront vs content**: an app whose primary job
   is buying goods is retail_marketplace or
   groceries_deals even if it streams video; an app
   whose primary job is watching/listening is Media
   even if it sells subscriptions.
8. **Health split**: workout/activity/sports tracking
   is fitness_sports; medication, symptoms, clinical
   and mental-health care is medical_wellness.
9. **Maps vs transit vs travel booking**:
   maps_navigation for maps/directions/GPS,
   transit_rideshare for public-transit times and
   rides, flights_hotels_auto for flights, hotels and
   car rental booking.
10. **News vs social vs reading**: publisher news is
    news; user feeds/forums are social_feeds; books,
    comics and long-form reading are books_comics;
    audio shows are podcasts, not music_streaming.

## Annotation contract

- Annotator A (source-derived): F-Droid fine-category
  mapping (`fdroid_domain`) or Wikidata type mapping
  (`wikidata_qid_map.py`), never the classifier output.
- Annotator B (rubric keyword): name + package tokens
  only, blind to A, to source categories, and to the
  classifier. Abstain when no rubric keyword fires.
- Agreement is reported as source-vs-rubric
  consistency. It is not human inter-annotator
  agreement and does not prove user mental models;
  the optional owner card-sort remains the human check.
- Locked benchmark rows require A/B bucket agreement.
  Disagreement rows are excluded, not force-labeled.
