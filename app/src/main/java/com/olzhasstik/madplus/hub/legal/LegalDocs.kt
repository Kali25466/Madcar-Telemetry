package com.olzhasstik.madplus.hub.legal

import android.content.Context

/**
 * Gizlilik Politikasi + Kullanim Sartlari metinleri ve kabul kaydi.
 *
 * Metin bicimi (LegalDocumentDialog bunu cizer):
 *   "## "  ile baslayan satir -> baslik
 *   "- "   ile baslayan satir -> madde
 *   bos satir               -> paragraf araligi
 *
 * Metinde ONEMLI bir degisiklik yaptiginda VERSION'i guncelle: mevcut kullanicilar
 * bir sonraki acilista yeni surumu okuyup tekrar kabul etmek zorunda kalir.
 */
object LegalDocs {
    const val VERSION = "2026-10-07-peer-reports"
    const val EFFECTIVE_DATE = "7 October 2026"

    val privacyPolicy: String = """
This Privacy Policy explains what information the Mad+ app ("Mad+", "we", "us") collects, how we use it and who we share it with. Mad+ is a community project for Madcar Racing players, run by the Mad+ team. Mad+ is not affiliated with, endorsed by or connected to the developers of Madcar Racing or to Discord Inc.

## 1. Summary
- Mad+ reads the network traffic of Madcar Racing only, through a VPN that runs locally on your own device.
- Mad+ does not read, route or inspect the traffic of any other app.
- We never see your Discord password or your email address.
- We do not sell your data, show ads, or use third-party analytics or advertising tools.
- Race results and ratings are visible to other Mad+ users and to the leagues you race in.
- After accepting these Terms and the Privacy Policy, and while signed in, Mad+ automatically shares app-recorded lap times and session-best full telemetry traces for global track and class benchmarks. Sharing is required to use Mad+ benchmark features; there is no sharing opt-out while signed in.
- Telemetry collected by Mad+, including your control inputs, may be used to train Chamy, our driving AI.
- Clearly impossible or manipulated laps may be reported automatically to the developers of Madcar Racing (see section 5).

## 2. Information we collect
Discord account. When you sign in with Discord, we ask Discord for the "identify" and "guilds" permissions. This gives us your Discord user ID, username, display name and avatar, and the list of Discord servers you are a member of. We use the server list only to show the leagues you belong to and your role in them. We do not receive your email address, password, messages or friends list.

Driver profile. The in-game name, racing number and nationality you enter in Mad+. These are stored on your device and may be shown next to your results in leagues.

Game telemetry. While a Mad+ session is running, Mad+ starts a local VPN on your device. Android only routes Madcar Racing's traffic through it; the rest of your internet traffic is not touched. Mad+ decodes data that the game already sends and receives, including:
- your car's position, speed, orientation and gear;
- your control inputs: steering, throttle and brake;
- lap times, sector times and race results;
- the same kind of information about the other players in your room (their nicknames, in-game player IDs, cars, positions and results), because it is part of the same game traffic.

Most telemetry is processed on your device to power the HUD and lap timing.

Race results and room data. When a race finishes, Mad+ sends the result to our server: room code, track, finishing order, the nicknames and in-game player IDs of the drivers, their car IDs, their best and fastest laps, and which entry was you. Mad+ also shares the list of drivers present in a room so that league tools can match drivers to their league entries.

Mad+ session lap benchmarks. After accepting the current Terms and Privacy Policy, and while signed in, Mad+ automatically sends completed lap times measured by its session lap timer and session-best full lap traces for global comparisons. Shared data includes your Mad+ driver name, track layout, car ID/class and lap time; full traces also contain position, speed, gear and recorded control inputs. The server keeps your fastest app-recorded lap per track and class. Existing local traces are not bulk-uploaded. These app-timed records are not taken from multiplayer race reports. Benchmark sharing is required while signed in; signing out stops future uploads.

Ratings. We calculate a Mad+ Rating from race results and store it on our server together with your level, number of races, wins, podiums, peak rating and rating history.

Data that stays on your device. Your settings, HUD layout, personal best laps, favourite tracks, crash reports and any telemetry recordings you choose to export to a folder of your choice. Crash reports are stored locally only; you can view or delete them in Developer Settings, and they are never sent automatically.

## 3. How we use your information
- To show the live HUD, lap timer, delta, radar and other overlays.
- To calculate lap times, personal bests, race results and your Mad+ Rating.
- To run leagues: standings, calendars, roles, stewarding and incident review.
- To detect cheating, abuse and manipulated results.
- To develop and train Chamy, our driving AI (see section 4).
- To find and fix bugs and to improve Mad+.

## 4. Chamy, our driving AI
Chamy is an AI driver developed by the Mad+ team. To teach Chamy how to drive, we may use telemetry collected by Mad+ as training data: track position, speed, car orientation and control inputs (steering, throttle and brake).

- Training data is used to learn driving behaviour. It is not used to profile you or to make decisions about you.
- Before telemetry is used for training, it is separated from your Discord profile.
- We do not publish raw training data.
- Chamy may take part in announced community events, such as exhibition races. Chamy will never be entered into public lobbies without being clearly identified as an AI.

If you do not want your telemetry to be used for Chamy, contact us (section 10) and we will exclude your data from future training. A model that has already been trained cannot "unlearn" what it learned, but your data will not be used again.

## 5. How information is shared
- Other Mad+ users: your in-game name, racing number, nationality, race results, rating and leaderboard position can be seen by other users.
- Other Mad+ users: after you accept the current Terms and Privacy Policy, your fastest app-recorded lap time, track layout, car class, Mad+ driver name and session-best full telemetry traces are automatically shared for global benchmarks while you are signed in.
- League administrators and stewards: results, room rosters and, where relevant to an incident, telemetry.
- Madcar Racing's developers: if lap data is physically impossible or clearly manipulated (for example, a lap far faster than any legitimate lap on the same track and car), we may send a cheating report to the game's developers. The report can contain your Discord user ID, your Mad+ driver name, a device identifier created by Mad+ (a hashed value, not your raw hardware ID) and the lap data that triggered the report (track, car class, lap time and the recorded lap trace). Reports are generated automatically from a fixed threshold (a lap more than 30% faster than the median lap on the same track and car class) and sent weekly. We do not report laps flagged only because of a possible track-limits or corner-cut issue, or sessions flagged as modded.
- Madcar Racing's developers, other players: while you race, Mad+ also watches the movement data the game sends about the other drivers in your room. If another driver (whether or not they use Mad+) repeatedly teleports or moves at a speed no car can reach, your app sends a short observation to our server: that driver's in-game player ID and nickname, the room code, the track, how many times it happened and the highest speed seen. Your Mad+ account is stored as the observer. A driver is included in the weekly report to the game's developers only when at least two different Mad+ users observed the behaviour. Observations are automatic, are a lead to check rather than proof, and contain no lap trace.
- Our Discord bots: to post results, standings and ratings in league servers.
- Service providers: companies that host our servers and databases on our behalf.
- Discord: sign-in is handled by Discord, and Discord's own privacy policy applies to it.
- Legal reasons: when we are required to by law, or to protect users and the service.

We do not sell, rent or trade your personal information.

## 6. How long we keep information
- Your sign-in session stays on your device until you sign out.
- Race results, ratings and league history are kept for as long as they are needed for standings and league history. If you ask us to delete your data, we delete it; where your results are needed to keep other drivers' results correct, we anonymise your entries instead.
- Your fastest Mad+ session lap per track and car class is kept until you delete shared session lap times in Settings or request account-data deletion. A later completed lap while signed in may create a new benchmark record.
- Data stored on your device stays there until you clear the app's data or uninstall Mad+.

## 7. Your choices and rights
- You can stop a Mad+ session at any time. No telemetry is read while no session is running. You can also turn off the VPN from Android's settings.
- You can sign out at any time.
- You can ask us for a copy of your data, or ask us to correct or delete it.
- You can delete your currently shared session lap times and uploaded full telemetry traces in Settings. While signed in after accepting the current Terms and Privacy Policy, later completed laps and session-best traces will be shared automatically again. Sign out to stop future sharing.
- You can object to your telemetry being used to train Chamy.
- Depending on where you live (for example under the GDPR in the EU or UK, or KVKK in Turkey), you may have additional rights, including the right to complain to your data protection authority.

## 8. Security
Data sent between Mad+ and our servers is encrypted in transit, and access to our servers is restricted. No system is perfectly secure, so we cannot guarantee absolute security.

## 9. Children
Mad+ requires a Discord account, and Discord requires users to be at least 13 years old (or older in some countries). Do not use Mad+ if you are under the minimum age for Discord in your country. If we learn that we hold data about a child under that age, we will delete it.

## 10. Contact
For questions or requests about your data, contact the Mad+ team on the official Mad+ Discord server.

## 11. Changes to this policy
We may update this policy from time to time. When we make significant changes, Mad+ will ask you to review and accept the new version before you continue using the app. The version and effective date are shown at the top of this page.
""".trim()

    val termsOfUse: String = """
These Terms of Use ("Terms") apply to your use of the Mad+ app and its online features, such as leagues, ratings and leaderboards. By using Mad+ you agree to these Terms. If you do not agree, do not use Mad+.

## 1. About Mad+
Mad+ is a free, unofficial companion app for Madcar Racing, run by the Mad+ team. It is not affiliated with, endorsed by or connected to the developers of Madcar Racing or to Discord Inc. Madcar Racing and Discord are trademarks of their respective owners.

## 2. Your account
- You need a Discord account to use Mad+, and you must meet Discord's minimum age requirement in your country.
- You are responsible for everything done with your account. Do not share it with others.
- One account per person. Do not create accounts to get around a suspension or to manipulate ratings.

## 3. The Mad+ VPN
Mad+ uses Android's VPN feature locally on your device to read Madcar Racing's game traffic. Only Madcar Racing's traffic goes through it; your other internet traffic is not routed through Mad+ or sent to us. You can stop the session at any time. Running Mad+ may occasionally affect your connection to the game; if that happens, stop the session.

## 4. Madcar Racing's own rules
Mad+ reads data from Madcar Racing. The game's developers may have their own terms about third-party tools. You are responsible for following the game's rules, and we are not responsible for any action the game's developers take against your game account.

## 5. Acceptable use
You agree not to:
- use Mad+ or its data to cheat or to gain an unfair advantage in races;
- fake, alter or tamper with race results, telemetry, ratings or reports;
- use bots or automation to drive in public lobbies or league races without the organisers' permission;
- attack, overload, scrape or try to break into our servers or APIs;
- impersonate other drivers, or use a name or racing number to mislead others;
- harass, threaten or abuse other drivers, stewards or administrators through Mad+ features;
- use Mad+ for anything illegal.

## 6. Results, ratings and stewarding
Results and ratings are calculated automatically from game data and can sometimes be wrong. League administrators and stewards may correct or void results and apply penalties, and their decisions within their own league are final. We may recalculate or reset ratings that were affected by bugs or abuse.

## 7. Chamy and your telemetry
You give the Mad+ team a free, worldwide, non-exclusive permission to use the telemetry and race data generated while you use Mad+ to operate Mad+ and to develop and train Chamy, our driving AI, as described in the Privacy Policy. You can withdraw this permission for future training at any time by contacting us.

After you accept the current Terms and Privacy Policy, app-recorded lap times, track layouts, car classes, your Mad+ driver name and session-best full lap telemetry traces are automatically shared while signed in to maintain global benchmarks, as described in the Privacy Policy. Benchmark sharing is required while signed in; sign out to stop future uploads.

## 8. Ownership
The Mad+ name, design, HUDs and Chamy belong to the Mad+ team and its contributors. The Mad+ source code is distributed under the licence included in its repository, and nothing in these Terms limits the rights that licence gives you.

## 9. Availability and changes
Mad+ is a free community project. Features may change or be removed, and online services may be unavailable at times. We do not guarantee any particular uptime.

## 10. Suspension
We may suspend or end your access to the online features of Mad+ (such as leagues, ratings and leaderboards) if you break these Terms or put other users or the service at risk.

## 11. No warranty
Mad+ is provided "as is" and "as available", without warranties of any kind, to the extent permitted by law.

## 12. Limitation of liability
To the maximum extent permitted by law, the Mad+ team and its contributors are not liable for any indirect or consequential loss, or for loss of data, game progress or game accounts, arising from your use of Mad+.

## 13. Changes to these Terms
We may update these Terms. When we make significant changes, Mad+ will ask you to review and accept the new version before you continue using the app.

## 14. Contact
For questions about these Terms, contact the Mad+ team on the official Mad+ Discord server.
""".trim()
}

/** Hangi surumun kabul edildigini cihazda saklar. */
object LegalConsent {
    private const val PREFS = "madplus_legal"
    private const val KEY_VERSION = "accepted_version"
    private const val KEY_AT = "accepted_at"

    fun isAccepted(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_VERSION, null) == LegalDocs.VERSION

    fun accept(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_VERSION, LegalDocs.VERSION)
            .putLong(KEY_AT, System.currentTimeMillis())
            .commit()
            .also { persisted ->
                check(persisted) { "Could not save Terms and Privacy Policy acceptance" }
            }
    }
}
