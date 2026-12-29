package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

/**
 * Activation pins (design R2/R6, code-review blocker B1).
 *
 * Placed or subscribed content is a unit: an HTML widget's
 * html/css/js and subscriptions, a custom app bundle. The pin is a hash of the
 * whole unit plus per-component hashes (for diff summaries), stored in
 * private `filesDir/control/activation-pins.json`, excluded from
 * backup/sync/undo. Any component change deactivates the unit; content
 * is preserved, never deleted.
 *
 * Pinning is an explicit owner action naming the units, never a side
 * effect of saving: [activate] requires an ownerUi/ownerToken actor and
 * an explicit unit list, and a null/unknown/scoped/widget/custom
 * actor pins nothing. A plain owner config save therefore cannot
 * silently activate units planted by another writer; the owner reviews
 * [inactiveUnitDetails] (unit list + changed-component summary) and
 * activates exactly the units listed. Restore pins only under an owner
 * actor with `activateAutomation=true`, and reports the units pinned.
 *
 * Grandfathering is bundled-only and checks subscriptions too: an HTML
 * widget whose source still equals an APK-shipped widget-library package
 * AND whose subscriptions are empty or packageChanged-only (metadata,
 * no content) stays active.
 * Copying bundled source and subscribing to notification content is not
 * grandfathered. Owner widgets and custom apps are
 * inactive after the T1a upgrade until explicit owner activation.
 *
 * Bundled-source drift: a placed widget is a copy, so when an APK
 * update changes a bundled package's source the copy no longer equals
 * the shipped asset and used to deactivate as a never-pinned "new"
 * unit (agenda/clock after the consent-card source update).
 * [BUNDLED_SOURCE_HASHES] therefore also carries the source hash of
 * every bundled package version ever shipped, so an unedited copy of
 * any shipped version stays grandfathered; only an owner edit (or a
 * content subscription) deactivates it. When a bundled package source
 * changes, add its new hash here in the same commit — the unit test
 * fails until the current asset hashes are listed, and the old hash
 * stays listed for already-placed copies.
 * Corrupt pin storage fails closed for owner content. A downgrade
 * ignores pins (residual risk, documented); re-upgrade pins still match
 * unchanged units, and units changed while downgraded are inactive.
 */
internal object DikcizActivationPins {
    private const val FILE_NAME = "activation-pins.json"
    // Mirrors DikcizHtmlWidgetLibrary's seeded packages; the grant/manifest
    // snapshot tests pin this list against the assets tree.
    private val BUNDLED_PACKAGE_IDS = listOf(
        "home-dashboard", "command-deck",
        "quick-apps", "quick-note",
        "notifications-important",
        // T8 consented data widgets (grandfathered as bundled;
        // data access still needs per-widget consent).
        "agenda", "contacts-quick", "frecency-apps",
        "device-status", "clock-alarm", "weather", "muse-status",
    )
    /**
     * SHA-256 of html + NUL + css + NUL + javascript (UTF-8) for
     * every active bundled widget-library package version ever
     * shipped, grouped by package id. Retired packages live in
     * [RETIRED_BUNDLED_SOURCE_HASHES] instead. The grouping is
     * load-bearing: seeded
     * library copies and placed widgets whose source hash is in
     * their package set are refreshed from APK assets on upgrade
     * (owner-edited source, whose hash is in no set, is never
     * overwritten), and the flat union keeps activation
     * grandfathering working. See the drift note above.
     */
    internal val BUNDLED_SOURCE_HASHES_BY_PACKAGE: Map<String, Set<String>> = mapOf(
        "home-dashboard" to setOf(
            "60af14f4d9ab0e8e856f0ad52834a49a701a1f2a16c9992956a0f8861e57572e",
            "30158b8c84006d9b4749462871dd6f651c81f7c9691a64311726b9cfbcd5f8d6",
            "40b66f768b359c9ed8ebde7ff1a27be1c689b199d242337d84bdfbe4f83bdd73",
            "4785de480725250c0b257fb4865ba5839da65996ffb165112e8f37785ae1dc69",
            "acc0b27f4bd678d64db6ba7133eadcfd01b02505dfb812e9c50a5e5e1049ca14",
            "d38d42e076e415ddb09d98a0323e6a732f7d04a2e552b6d5406c90b2751facd9",
        ),
        "command-deck" to setOf(
            "bc115265de9f069093a831ccf7e0dee43d01ed274a698a0b09f2e9458d07ace5",
            "870db2b5f86814c482202f52a4783956da38908b11b30462353b6ecb042803aa",
            "93523061067c7ae206bba52f63e0f81e1f4f499cfe7b15a727f1726628a999ec",
            "9cc92bb015d6cf1130022a9691af67561d0f1456350cd3e8f3d595963fba2ea4",
        ),
        "quick-apps" to setOf(
            "f4baf408cfa1b6330a37a5a4ff3cc7dfe4e1573413dd783049c07c186a2a03be",
            "7434a5fcb01a78b8b8c4da9e907386a2fc544db5c1ef1dae37f66ec09dcc9755",
            "846514efcff62eae9ffae54e5aaec1d3934633426895ed98f4f9334a9eb924bf",
            "f340686a19dcd7f76eab1959455d3849a9ebd71a0c56dc6341bd4cf7aad1af0c",
            "f3dd7d204cc7d853b783afd6c72795cd4903ee7b52bfd45636ed6e1f88efef87",
            "f43e46d02ba88952f49961cf442f73e6ca0586c9e308c868a3043570b09d4b8f",
        ),
        "quick-note" to setOf(
            "14ad27106f9c466acde44673e4cc24e0cdc9cdd3e4cb04c2c3102a028b1e162b",
            "1131f88d1f0c2a1e990a65badcd9b655d91bf38b9f222f00f93776c3d81990bd",
            "746bf064d7b480c049faeb923424fcaec14d5f225797e682406581d3b4a8b588",
            "8e8912b375cf3e6cf69cdb2191a29593bd4ba0263a2df083d4d0ec60dc6e4208",
        ),
        "lock-screen" to setOf(
            "a0662517bcfb7f4a5d3a5b9ff921c374a78a68ebd8ca3c80110cefce357b7355",
            "ace9643c41c4e55dc70ae89fd96477eef147b0769fca0c627d17962114505732",
            "e86e89d2dccde84339e0dab47c2b1da92dc38cbd4393066c7e235ee3ec1503bd",
        ),
        "notifications-important" to setOf(
            // PL-10 W5: rename "Privileged settings" hint to real screen name.
            "1d5f9ac3e638da6c64cfc0b5b14e44f7a04a714a54d1bf06721707ea65fb96de",
            "755c72b12e7d9b0d19d8aab346d56f59c9880121dd60590f6285a0d03901ca49",
            "3dba479f46cc0ef53b982d8925f83fb2268e519e14f64c73f7dd6dd50ada18cd",
            "958eab89b09048828e01c6ce755b907ce8bd1239d8fb1fde7cee0773195d9543",
            "b350d666671568e8954709bb2d7fb954c837a12d0ec51f1799964d39117e61e2",
            "c14432fdef21ad2af0e6aeead6c64e6b4fdd72e7eceea14571c679111ded85f8",
            "cfa13b5bb358346265882fe5c69709ab759edcd885e27857a41a9abd3ac77253",
            "215fcb00f4679117e5666ba6bf856a788f42b7e8788fd9949418820194c07252",
        ),
        "agenda" to setOf(
            "c9fe2913fe8590bcfe74ebb782c5ec6aaa31f9c7f80ea1630cc163bd5b40bb8d",
            "13f7f557a3e615267da8bf72e974a6e8c6dd816ee0228a7b37b557535975f2b3",
            "2b91abfaca0f9af4deec2fed2c22dea196651aad6b72e9f0e1b3b609f8d4e0b9",
            "4a5821220d4411c560355ae3cfd7807dad0a53e2590155fd4e5f578499767a18",
            "4ed9ad49908434d8a9b6dee52ed47591743e910a927a0fdd0ceb66e799e803d8",
            "dce573bd08eee6e1c2072e7e89bc8d75cfeb7bd20dfe033a17c89b7288bbbe54",
            "f689969684352fc082a78f8dce2a50729e4b30fea80684655446b8e6bf58ebfb",
            "ffd9a0ca4c702a919c2ec88f2e587350433b390ad37eb79539e089621c48a632",
            "f81d6f36ffe51db7e6e0c15eebfd4f5cf6f461d9a7703101f5e690c92a864152",
        ),
        "contacts-quick" to setOf(
            "e90d8ef33a83d5132efc17429158568e2dcf5246319e3b5a89a19fd0dce5f143",
            "0b36d353e503c07e81281c0f6d23edf7cf451f53dea6b622fa4fb6307bc1ba66",
            "4feb5bbdef0a189d4fae1789e647cf15753f1924baa69a7f9ceef3d5654095b3",
            "5d66346e45fef9c4d22efb4f52cec48047a35583e1f793f567a6f9e99e92240c",
            "a6c40457076d8513fd8a24777cd3859bab9904586daf8b98c25d3b52568e4479",
            "fd63c02825fb8d38731f475668bce3cae59a6919431689a268c57cc8fcdb79c2",
            "75f0ba6bc2df25732670f6804a6283f2c272bf872b94bb0e48fb8bba7db35f2f",
        ),
        "frecency-apps" to setOf(
            // D30-3: grouped cluster chip/rail reserve.
            "44d02822e457517d17b506dcba43dc8fe20afdbb47e94e6c8ee459e27d13d139",
            // D29-5 review: terminal fit shed and status
            // re-fit, labels never clip in a short card.
            "264016c772a9e0268509a5a8b9941fa92826675f2f3a9e4ed9c6c02c7076249d",
            // D29-5: no search bar, Filter as last tile,
            // label block follows font scale.
            "069fe84bdbfb1db83b3f104baab6ce75680046da66d7ea96290ea71bf195d241",
            // PL-5.9: kit colour vars, 1.5x font scale + scroll, reduced motion.
            "cb90632aa4cfa881816170710f4670505a5226c0fea4b8f511d543d0bfa50eec",
            // Merge round 1 (B1 home-return + B8 FQ1/CF1),
            // also the SURF-T base merge: combined
            // frecency-apps source as shipped in 0.112.0.
            "74422fb41033cc514f48272c8cf278fbbfe8d21c4d6db3e086d23316f0ad43b0",
            // Home-return bundle: frecency-home-return
            // clears search, frecency-package-change
            // refreshes the pool on uninstall.
            "6697be7a4a0f5aa6ff58b11114cb705e348413be441eccbad619f04542d8b20c",
            // CF1 review fix: filter rows are listbox
            // options with aria-selected (TalkBack can
            // speak the label), preview icons queue at
            // 30px and batches size from the largest
            // job so the size-blind cache stays sharp
            // for grid tiles.
            "00c77f8ecf98351b74f52c1bd6dfccc93ff961b1909b2b214981704cc10f893d",
            // CF1: category filter rows show a start-aligned
            // preview row of up to four tiny member icons
            // under the category name, replacing the single
            // representative icon.
            "12fc86076a2a5852d6f50875a5ed3d607a19de2201dda06865095682f76ff617",
            // FQ1: reserved tile stack (icon + 24px) and
            // status-row fit; labels no longer overlap.
            "d708308033be0ef87a069f3f7419533aea52365616169e4b7a6275e7763fc375",
            // AN-F1 N5: JS labelStrong per-term winning
            // channel (window resets initialism flag).
            "ff1d0c2c7521f078d32246067a57f7c99aec5df9ad5278750b7a9c16e7228fd7",
            // P5b Add 6 parked: strong/weak Tier 2 order
            // class in the pure-JS scorer (Kotlin parity).
            "083375e2beaf2282d641b062d91a3818c19a2aac7a9a76a3b9b8f28e496f77aa",
            // P5b Add 5 on P2.2 (0.110.0): contiguous-window
            // search channel + C3 hardening in the pure-JS
            // scorer, merged with the P2.2 app-cell long-press
            // (window.frecency.openAppMenu). Fields unchanged.
            "10340cc7a91fd1aab3309830cebf930ff24c6521c635bc1e7c9b319e10f2e5fa",
            // P2.2: app-cell long-press opens native app menu
            // via window.frecency.openAppMenu. Fields unchanged.
            "2f2a7c64e0f136a98da706f3a6f1e0b5cb9cad6199002ede32bc0faf28783714",
            // P5b Add 5 pre-rebase (never shipped): window
            // channel without P2.2. Fields unchanged.
            "5aede0928ce5cb259163d717afb0006e6bb62559cb956bed31e41261a4089532",
            // Search ranking: unified keyboard-aware scorer
            // (pure-JS port of the launcher ranking, with
            // neighbor-mask pre-filter and per-item cache).
            // Fields unchanged.
            "0978c2795de25675ca48b7c0da4ffb28bcf716018fc579e0ee8f9837550a99ae",
            // 0.95.0: search x clear button + Enter clears.
            // Fields unchanged.
            "39476b5ee7b1a60ca22f47f410713c5da6dac3d8ce3de98ac0d1d9294eea1236",
            // 0.94.0: linear vertical scrub selection for
            // the left-side filter list (was angular fan
            // mapping onto list rows). Fields unchanged.
            "9d4f496a9eaa94e0f36a33cd9c22cc8c9337700cce2e436eb317013c3c01ca08",
            // 0.90.0: sector list down the left side (swipe
            // direction maps rows), representative icon fix.
            // Fields unchanged.
            "1c21166cbee658d4f183d3a0ff7f0a64b5fdb204160ab24da6226dffb6c01d7d",
            // 0.88.0: search blurs when the widget hides
            // (page switch), so returning does not restore
            // focus and pop the keyboard. Fields unchanged.
            "200fce9d3f7dabdc1307e696349da5a66f5fe53fb5caf6b2a7523e716581613f",
            // 0.85.0: batch WebP icon fetch (one bridge
            // round trip per 24 icons). Fields unchanged.
            "5e7c05c3f1769e6029b2fcd0163cebf24bc114b64dfaa72ad637addf1a2108bc",
            // 0.83.0: every category earns a radial sector
            // (compact staggered chips), denser gesture-
            // filtered grid. Fields version unchanged.
            "1164aeecb54624b75c94dbbae08a0ffdacc09d5811e33f1b8ce57d382253f6d0",
            // 0.82.0: radial semantic pre-filter — sectors
            // anchored by representative apps (category /
            // starting letter), whole pool filtered before
            // top-N. Fields version unchanged.
            "8ea0e061515f58040748e90b26d6a9713dfe3ca1a7a10c0ffb625fe727ce3c4e",
            // 0.81.0: one cluster per category in the top-N
            // (no repeated dividers); radial filter drops the
            // "Other" bucket for seven real initials.
            // Fields version unchanged.
            "2e7790e5838286622473ee1e5ca41a25bc25b9a64fa745273d6017b10f9f5db3",
            // 0.80.0: strict grid, top-N fits one page (no
            // scroll), category markers overlay cluster-start
            // tiles instead of flex-wrap divider rails.
            // Fields version unchanged.
            "bbe223f076351ee1099c48f0dbdbb965ead63d79bd9c040654516964f6d52de6",
            // 0.79.0: category dividers are slim vertical
            // rails in a flex-wrap flow, not a whole tile
            // slot per label. Fields version unchanged.
            "3bbcedb77f2975a1971e64b5bc7426ff7bbccd28c928a767b79353df1c6e472a",
            // 0.78.0: weak category grouping in the tall
            // layout (inline divider chips in one most-used
            // grid; no category sections/index). Fields
            // version unchanged.
            "1465138a259d257a078fff0f374686f3fe9cc71496d569092788bf66ac703f20",
            // 0.77.0: frecency-first tall layout (most-used
            // grid + collapsed category index), lazy icons.
            // Fields version unchanged.
            "fc12d8e7ec248254974120ac7947c675d9b67eef6fd3fea67113c985c2235f6f",
            // 0.76.0: load error names plain reason + code
            // with a Try again button. Fields version
            // unchanged (still v2, consent re-prompts from
            // the v1 consent once validation passes).
            "502594f3a869bd74ac48fbcc81db2ae1c43a2ba8627bdf616b3a5d3573b666c6",
            // 0.75.0: unified options (state.options columns/
            // iconSizeDp/showLabels), smaller 48px sectioned
            // default icon. Fields version unchanged.
            "acddee0fea7ffc1d09f94a26d490d73aa6c84242621c45783999a5693a78dfcd",
            // 0.75.0: whole-pool categories/dock flags (frecency
            // fields v2, so consent re-prompts once), category
            // sections, common-initial radial sectors.
            "9ac55dba672404f9a174678b9531afbcc44826a934c04a91e5fa439a45797740",
            // 0.74.0: real-icon swap fix, four-column grid,
            // radial letter-group filter. Fields unchanged.
            "69e6552000689148cda928814d1d4258c01e3747a2980534a083e3f36d784a94",
            // 0.73.0: bridge-ready loading fix + dwell/centre
            // gesture letter pad. Fields version unchanged.
            "0353a6e723d0a5a367f0a8ac131bde612c0a0bddd8ef111d2a9bfdd584362b3d",
            // 0.72.0: in-widget search + gesture letter pad.
            // Fields version unchanged, so placed copies refresh
            // and consent carries over without re-prompting.
            // Second hash: letter pad declares its gesture
            // region to native (paging/long-press carve-out).
            "24cb542aac67bf3bbdab0d476c003a48558de5cc4d5101fc93ae1e33d5140701",
            "1aeaf55b2fed0f8e2ccdc0eeb9db227c6b22a1eb7deb221d7bc85e85da3b5af3",
            "21b4d63559ae227de12185a1e1afbe249fde410b00fc9518f0d5e9525aaf049f",
            "2a97dc647dce5e35ad5034224a6382012f46c02c93d72c4357d420f797b04709",
            "64275e294a33c046edd1d21b59cee9721a889f0d2db1d2d87694b66ccf3df913",
            "81b01aacd76c9bde986d924842b5a5b285f6920c552e41f618a73ec6f9857260",
            "b7cb250aaacf8cb1ccdb4ce1df4780ad71a08f171d3e9db096e23d22036913aa",
            "e09cfcac97ae61dfeb91c980c0098b19694e1723ac85d5eae841793e5e0690b3",
            "78c70ac0e9b357df4c3dfdb0fcc3c1500187c7b704c82a945a623fc677260e83",
        ),
        "device-status" to setOf(
            "4392ba1e3e7f350a104811fdd45c71ce258f383983e6d1622e51564656ea3c2f",
            "0714eb6e36d43fdd1fc68ca952c6834d76bc890259ab78d9e7c6c8c6edc18933",
            "299696586c886c4950f55c3edab214b70771deb730f10edfd92d0bd93446d546",
            "36b518c25df743abff684cbc86d0363ca396f56637188ffa85d3d1ade45d1bc1",
            "517b6b46568e811cabdfbb9c4547063f3885688ef588b0d7557fa7184d026c91",
            "94795a03a67154ef72405b78b85d07f3b837b6d92c2049e0fca3287c38f92a32",
            "a79768e3046683fb5d48d1571b0aa507ebc23eac8dddeb6478ea73b8d36049eb",
            "c1744a61aed10a41940aac057a8dc2c87b964be79e22134bd711ea6461cb571a",
            "f7a7adf123c89c0990f6dede55c69dc7c021fdfa56e3c67629392ce905e5a8f3",
            "90cf0a4c6286a425fe9585d0b0c2624b6cda110855289146151d6464b2dc3101",
        ),
        "clock-alarm" to setOf(
            // PL-5.9: kit colour vars, 1.5x font scale + scroll, reduced motion.
            "5ff8d7c37c1b0d0a430c7992a866221995e3c17a720713df0d2861e8fd524750",
            // 0.95.0: alarm element is a button opening the
            // system alarms page. Fields unchanged.
            "b4d8a8ce99869164c9524bae619bf8f11fbe56879603e561ce3df82a1a3e9246",
            "1bacbe5ddc1bc0ff99a566cb4eeede0ba592bccb68a4e9687cab5224e806710c",
            "311a9b7e81cd8dc0e0eacebdc42d58d24f4bd19b2ac47906e255f45f8bfe612b",
            "3b81f4b3f63f54a6e080a482107151c75b32d9f2d619f8dc038cfec90273a8e6",
            "49d196ad4b6e94e3c09bc4b28c10a8f02ddce4e46f77d4c837eb721c792c9799",
            "56197878b55545400e0339787dc0ac21d7795ffa1e91ce579eda4e0078df7f2c",
            "c2c867c3e3dad2b052258409d6783010bea82aff5a5b0e4b3f9ad92c97f5c48c",
            "e21339922bd97cfce2f0370eeb8fd6355d2732f9123f9420aef261cc99b6a6fb",
            "e02d145ac6cc3202085c10f95f2890723049844f61197dea7fdb9db17e5ab39e",
            "15b2efaaf6237737627bd3b2ea4ab5343154a7ea04b567a6435920fe04238697",
        ),
        "muse-status" to setOf(
            "6e7f504aa22af946e4937df63a74db22d9cb2c03f8829570f20abeec707ec2fc",
            "4d28d8fab8e68e034215c5ed0d95fd1b9c622212ed1017c03d4313fb8330d810",
            "d28fac0aa04770c1cc1f45f49bf0baf120b5d39861c0368e7cacdb06230fae12",
        ),
        "weather" to setOf(
            "278ba5aa68c73254ffe32b7331b3250435f95c545f1c20b3f105deeee1e293ae",
            "1590b52d46616bc2717b92623b3d412d7c6595ff1b157a3e96f5dd5caf5d75c3",
            "f608309afdabfc03d0c52136dcdef2244ce9b1cb5204d7f9c9e68e53281d4efb",
            "b3d46284199018b1d7067695d5b4dfe5472c4c627263142c949a72aa60acd3f4",
            "6aeb8beca8139843841ae1fd2c4fbe1e519137a0cd62c50ce369c3259922af02",
        ),
    )


    /**
     * Historical source hashes of bundled packages retired in
     * 0.104.0 (`most-used-apps`, `app-launcher`, `brightness`):
     * no longer seeded from APK assets, so they are absent from
     * [BUNDLED_PACKAGE_IDS] and [BUNDLED_SOURCE_HASHES_BY_PACKAGE].
     * The hashes stay folded into the flat [BUNDLED_SOURCE_HASHES]
     * union, so an already-placed unedited copy stays
     * grandfathered (active, no activation prompt), while
     * [bundledPackageIdForHash] and [isBundledSourceHash] check
     * the active map only and never match them — placed-refresh
     * and library-refresh therefore never touch a retired copy.
     * Already-seeded copies under
     * `/sdcard/Frecency/widget-library/` are never deleted and
     * keep listing in the picker; retirement stops new seeding
     * only.
     */
    internal val RETIRED_BUNDLED_SOURCE_HASHES: Map<String, Set<String>> = mapOf(
        "most-used-apps" to setOf(
            "0221528efbcd93647cb733382bc46ba9dd4cd2b933caff6bfc27cbd70b6ced50",
            "25c97d71fc10bdb1108d5bca77076358904ac9fc79ba79961bea238f140d23c3",
            "422a42122e280afc0c13d427bf34a1f94f15e9dc7cc706a8617da323287a9950",
            "6f3775d74263ef71eb2ea00ad8c048b8374d54454907be57cf7f71e0f0283451",
            "87f2b62b555cfc98033cbf0eb487cc1ddbd37c1efdf4178ee54d59790a6039f7",
            "97d735b31b44fbc48264d565795e950332fed011013e23b7168aee996b9b09cd",
            "b01318407c699aaf161a86e0b42aa75899cddfd67cd056497057c01b01d7bd82",
            "d3e14544d476655620049c4bb4ba7c843d70795053963e7a10be2f3506409acd",
        ),
        "app-launcher" to setOf(
            "15f229c1ad58efb6e1dc0957a05274e54fc40825edefb5f7a4831b8354f64681",
            "6582434bf9dd587a7dc09f23182acde8c493cfd110e1094724c2a1d4c88c2590",
            "b99c4a1041ef10d0fff2867c0f5fe312ce1e05be30051e4164194a60f20febec",
            "bf842894b264fe943cd880f199996263fcea203de5543a6e478e73d8d1b2cff2",
            "d0f1e87bb8df16648413ba18cea11f77534ca22309e7ad37464fe25a4e9b9e8d",
        ),
        "brightness" to setOf(
            "0b15424d39f7217cfe578f9a9ec98cca1222f9a7b5fd55cdc3ef3ac3fe0181ea",
            "0e159302894ee91a68b0e18ff06b20913ee88638961d79372acdb2f57acb1ca1",
            "93541e76d2e9c05a40488678bf9656ba743122741e82f0a7e3f2642ba285f436",
            "a44f7deb3a7e5e21e6bb0221ed808faa3bfba3098f66e949dcbb07b74a1a0681",
            "afd4e01759467442a7ca3a6f8022e3ffbb2b5986d2f5439fa43dd9738f73aed7",
        ),
    )


    /**
     * Flat union of every shipped bundled source hash, active
     * and retired: the activation-grandfathering predicate.
     */
    internal val BUNDLED_SOURCE_HASHES: Set<String> =
        (BUNDLED_SOURCE_HASHES_BY_PACKAGE.values +
            RETIRED_BUNDLED_SOURCE_HASHES.values)
            .flatten().toSet()

    /** Seeded bundled package ids, in seeding order. */
    internal val BUNDLED_PACKAGE_ID_LIST: List<String> = BUNDLED_PACKAGE_IDS

    /**
     * True when [hash] is a shipped source of the active
     * bundled [packageId]. Retired packages never match, so
     * library refresh never overwrites a retired copy.
     */
    internal fun isBundledSourceHash(packageId: String, hash: String): Boolean =
        hash in (BUNDLED_SOURCE_HASHES_BY_PACKAGE[packageId] ?: emptySet())

    /**
     * The active package whose shipped set contains [hash],
     * if any. Retired hashes return null, so placed-refresh
     * never touches an already-placed retired widget.
     */
    internal fun bundledPackageIdForHash(hash: String): String? =
        BUNDLED_SOURCE_HASHES_BY_PACKAGE.entries
            .firstOrNull { hash in it.value }?.key

    private const val VERSION = 2
    private const val LEGACY_VERSION = 1

    fun widgetKey(widgetId: String) = "widget:$widgetId"
    /** One pinnable unit: whole-unit hash plus per-component hashes. */
    internal data class Unit(
        val key: String,
        val hash: String,
        val components: Map<String, String>,
    )

    /** A present-but-inactive unit, for owner review before activation. */
    internal data class InactiveUnit(
        val key: String,
        val kind: String,
        val id: String,
        /** "new" (never pinned) or "changed" (pin exists, hash differs). */
        val change: String,
        /** Component names whose hash differs from the pin; empty for new. */
        val changedComponents: List<String>,
        val currentHash: String,
        val pinnedHash: String?,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("unit", key)
            .put("kind", kind)
            .put("id", id)
            .put("change", change)
            .put("changedComponents", JSONArray(changedComponents))
            .put("currentHash", currentHash)
            .put("pinnedHash", pinnedHash ?: JSONObject.NULL)
    }

    private fun unit(key: String, components: Map<String, Any?>): Unit {
        val componentHashes = components.mapValues { (_, value) ->
            hash(JSONObject().put("value", value ?: JSONObject.NULL))
        }
        val whole = JSONObject()
        components.forEach { (name, value) -> whole.put(name, value ?: JSONObject.NULL) }
        return Unit(key, hash(whole), componentHashes)
    }

    fun isUnitActive(context: Context, unit: Unit): Boolean =
        pins(context)[unit.key]?.hash == unit.hash

    /**
     * TOCTOU guard for reviewed activation: keys in [units]
     * whose current hash differs from the hash the owner
     * reviewed in [expectedHashes] (a missing entry counts as
     * changed). Activation refuses the whole request when this
     * is non-empty, so content swapped between review and
     * activation is never pinned unreviewed.
     */
    fun changedSinceReview(
        units: Collection<Unit>,
        expectedHashes: Map<String, String>,
    ): List<String> = units
        .filter { expectedHashes[it.key] != it.hash }
        .map(Unit::key)
        .sorted()

    /** Explicit owner deactivation: remove pins for exactly [keys]. */
    @Synchronized
    fun deactivate(
        context: Context,
        actor: DikcizActor?,
        keys: Collection<String>,
    ): List<String> {
        if (!DikcizActorContext.mayActivate(actor) || keys.isEmpty()) {
            return emptyList()
        }
        val merged = pins(context).toMutableMap()
        val removed = keys.filter { merged.remove(it) != null }
        if (removed.isEmpty()) return keys.sorted()
        val file = storeFile(context)
        val parent = file.parentFile ?: return emptyList()
        if (!parent.exists() && !parent.mkdirs()) return emptyList()
        val pinsJson = JSONObject()
        merged.forEach { (key, pin) ->
            pinsJson.put(
                key,
                JSONObject().put("hash", pin.hash)
                    .put("components", JSONObject(pin.components as Map<*, *>)),
            )
        }
        val document = JSONObject().put("version", VERSION)
            .put("pins", pinsJson)
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        return try {
            output = atomicFile.startWrite()
            output.write(document.toString(2).toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
            atomicFile.finishWrite(output)
            // A pin change can arm or disarm accessibility demand
            // (widget/machine deliverability); re-resolve.
            DikcizAccessibilityDemandCoordinator.syncAsync(context)
            keys.sorted()
        } catch (_: Exception) {
            output?.let(atomicFile::failWrite)
            emptyList()
        }
    }


    fun widgetUnit(widget: HomeWidget): Unit? = when (widget) {
        is HtmlHomeWidget -> unit(
            widgetKey(widget.id),
            linkedMapOf(
                "html" to widget.html,
                "css" to widget.css,
                "javascript" to widget.javascript,
                "enabled" to widget.enabled,
                "subscriptions" to JSONArray(widget.eventSubscriptions.map(::subscriptionJson)),
            ),
        )
        is SuggestionsHomeWidget -> unit(
            widgetKey(widget.id),
            linkedMapOf("suggestions" to widget.id, "enabled" to widget.enabled),
        )
        else -> null
    }


    fun widgetHash(widget: HomeWidget): String? = widgetUnit(widget)?.hash

    private fun subscriptionJson(subscription: DikcizAutomationSubscription): JSONObject = JSONObject()
        .put("event", subscription.event.persistedValue)
        .put("minimumIntervalMilliseconds", subscription.minimumIntervalMilliseconds)
        .put("coalescingKey", subscription.coalescingKey ?: JSONObject.NULL)
        .put("packageNames", JSONArray(subscription.packageNames.sorted()))
        .put("alarmIntervalMilliseconds", subscription.alarmIntervalMilliseconds ?: JSONObject.NULL)
        .put("customEventName", subscription.customEventName ?: JSONObject.NULL)

    /** Canonical JSON: object keys sorted recursively, then SHA-256. */
    fun hash(unit: JSONObject): String {
        val canonical = canonical(unit).toString()
        return DikcizCanonicalJson.sha256Hex(canonical.toByteArray(StandardCharsets.UTF_8))
    }

    private fun canonical(value: Any?): Any? = when (value) {
        is JSONObject -> JSONObject().apply {
            value.keys().asSequence().sorted().forEach { key -> put(key, canonical(value.get(key))) }
        }
        is JSONArray -> JSONArray((0 until value.length()).map { canonical(value.get(it)) })
        else -> value
    }

    private fun storeFile(context: Context) = File(context.filesDir, "control/$FILE_NAME")

    private data class Pin(val hash: String, val components: Map<String, String>)

    @Synchronized
    private fun pins(context: Context): Map<String, Pin> {
        val file = storeFile(context)
        if (!file.exists() && !File(file.path + ".bak").exists()) return emptyMap()
        return try {
            val document = JSONObject(
                AtomicFile(file).openRead().use { it.readBytes().toString(StandardCharsets.UTF_8) },
            )
            val pins = document.getJSONObject("pins")
            when (document.opt("version")) {
                // v1 pins carry no component hashes; diff summaries for
                // them report the whole unit as changed until re-pinned.
                LEGACY_VERSION -> pins.keys().asSequence()
                    .associateWith { Pin(pins.getString(it), emptyMap()) }
                VERSION -> pins.keys().asSequence().associateWith { key ->
                    val entry = pins.getJSONObject(key)
                    val components = entry.optJSONObject("components")
                    Pin(
                        entry.getString("hash"),
                        components?.keys()?.asSequence()
                            ?.associateWith { components.getString(it) }.orEmpty(),
                    )
                }
                else -> emptyMap()
            }
        } catch (_: Exception) {
            // Corrupt pin storage fails closed: owner content inactive,
            // bundled content still grandfathered.
            emptyMap()
        }
    }

    /**
     * Explicit owner activation of exactly [units]. Returns the unit keys
     * pinned. A null, unknown, scoped, widget or custom-app actor
     * pins nothing and returns an empty list; callers that must surface
     * the denial check [DikcizActorContext.mayActivate] first.
     */
    @Synchronized
    fun activate(context: Context, actor: DikcizActor?, units: Collection<Unit>): List<String> {
        if (!DikcizActorContext.mayActivate(actor) || units.isEmpty()) return emptyList()
        val merged = pins(context).toMutableMap()
        units.forEach { merged[it.key] = Pin(it.hash, it.components) }
        val file = storeFile(context)
        val parent = file.parentFile ?: return emptyList()
        if (!parent.exists() && !parent.mkdirs()) return emptyList()
        val pinsJson = JSONObject()
        merged.forEach { (key, pin) ->
            pinsJson.put(
                key,
                JSONObject().put("hash", pin.hash)
                    .put("components", JSONObject(pin.components as Map<*, *>)),
            )
        }
        val document = JSONObject().put("version", VERSION).put("pins", pinsJson)
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        return try {
            output = atomicFile.startWrite()
            output.write(document.toString(2).toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
            atomicFile.finishWrite(output)
            // A pin change can arm or disarm accessibility demand
            // (widget/machine deliverability); re-resolve.
            DikcizAccessibilityDemandCoordinator.syncAsync(context)
            units.map(Unit::key).sorted()
        } catch (_: Exception) {
            output?.let(atomicFile::failWrite)
            emptyList()
        }
    }

    /** All pinnable units in a configuration, keyed by unit key. */
    fun configurationUnits(configuration: HomeConfiguration): Map<String, Unit> {
        val units = mutableMapOf<String, Unit>()
        for (page in configuration.pages) {
            for (widget in page.widgets) {
                widgetUnit(widget)?.let { units[it.key] = it }
            }
        }
        return units
    }


    fun isWidgetActive(context: Context, widget: HomeWidget): Boolean {
        if (widget is SuggestionsHomeWidget) return true
        val unit = widgetUnit(widget) ?: return true
        if (pins(context)[unit.key]?.hash == unit.hash) return true
        return widget is HtmlHomeWidget && isBundledWidget(context, widget)
    }


    /** Source hash keying [BUNDLED_SOURCE_HASHES]. */
    internal fun bundledSourceHash(
        html: String,
        css: String,
        javascript: String,
    ): String = DikcizCanonicalJson.sha256Hex(
        (html + "\u0000" + css + "\u0000" + javascript)
            .toByteArray(StandardCharsets.UTF_8),
    )

    /**
     * Bundled grandfathering: source still equals an APK-shipped package
     * (current asset, or any shipped version by hash) and subscriptions
     * carry no content authority (empty, or packageChanged metadata
     * only, as in the bundled starter).
     */
    fun isBundledWidget(context: Context, widget: HtmlHomeWidget): Boolean {
        if (widget.eventSubscriptions.any {
                it.event != DikcizAutomationEventType.PackageChanged
            }
        ) {
            return false
        }
        if (bundledSourceHash(widget.html, widget.css, widget.javascript) in
            BUNDLED_SOURCE_HASHES
        ) {
            return true
        }
        for (packageId in BUNDLED_PACKAGE_IDS) {
            val html = assetText(context, "widget-library/$packageId/index.html") ?: continue
            val css = assetText(context, "widget-library/$packageId/style.css") ?: continue
            val javascript = assetText(context, "widget-library/$packageId/script.js") ?: continue
            if (widget.html == html && widget.css == css && widget.javascript == javascript) return true
        }
        return false
    }

    private fun assetText(context: Context, path: String): String? = try {
        context.assets.open(path).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    } catch (_: Exception) {
        null
    }

    /**
     * Units present but not active, with the changed-component summary an
     * owner reviews before explicitly activating them.
     */
    fun inactiveUnitDetails(
        context: Context,
        configuration: HomeConfiguration,
    ): List<InactiveUnit> {
        val pins = pins(context)
        val units = configurationUnits(configuration).values
        return units.mapNotNull { unit ->
            val pin = pins[unit.key]
            if (pin?.hash == unit.hash) return@mapNotNull null
            if (unit.key.startsWith("widget:")) {
                val widget = configuration.pages.flatMap { it.widgets }
                    .firstOrNull { widgetKey(it.id) == unit.key }
                if (widget is SuggestionsHomeWidget ||
                    (widget is HtmlHomeWidget && isBundledWidget(context, widget))
                ) {
                    return@mapNotNull null
                }
            }
            val kind = unit.key.substringBefore(':')
            InactiveUnit(
                key = unit.key,
                kind = kind,
                id = unit.key.substringAfter(':'),
                change = if (pin == null) "new" else "changed",
                changedComponents = if (pin == null) {
                    emptyList()
                } else if (pin.components.isEmpty()) {
                    listOf("unit")
                } else {
                    (unit.components.keys + pin.components.keys)
                        .filter { unit.components[it] != pin.components[it] }.sorted()
                },
                currentHash = unit.hash,
                pinnedHash = pin?.hash,
            )
        }.sortedBy(InactiveUnit::key)
    }

    /** Inactive unit keys, for status surfaces. */
    fun inactiveUnits(context: Context, configuration: HomeConfiguration): List<String> =
        inactiveUnitDetails(context, configuration).map(InactiveUnit::key)
}
