package com.rustube.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Un Drive pour les essais. */
class FakeCloud : CloudFiles {
    val files = LinkedHashMap<String, Pair<String, String>>() // id -> (nom, contenu)
    var writes = 0
    private var n = 0
    override fun list() = files.map { CloudFile(it.key, it.value.first) }
    override fun read(id: String) = files[id]?.second ?: throw CloudMissing()
    override fun create(name: String, body: String): String {
        val id = "f${++n}"
        files[id] = name to body
        writes++
        return id
    }
    override fun update(id: String, body: String) {
        val f = files[id] ?: throw CloudMissing()
        files[id] = f.first to body
        writes++
    }
}

/** Un appareil : ce qu'il sait, et l'heure qu'il croit être. */
class Device(val id: String, private val cloud: CloudFiles) {
    var known: Map<RecKey, Rec> = emptyMap()
    var state = SyncState()
    var clock = 0L
    val edits = Edits(id) { clock }
    val lib get() = Library(known)

    fun apply(r: Rec?) {
        if (r != null) known = known + (r.key to r)
    }

    fun sync(at: Long, pull: Boolean = true): SyncOutcome {
        clock = at
        val out = SyncEngine(cloud, id).run(known, state, pull)
        // comme l'appli : une ligne reçue n'est gardée que si elle l'emporte encore
        for (r in out.news) if (known[r.key]?.let { r.beats(it) } != false) known = known + (r.key to r)
        state = out.state
        return out
    }

    fun flames() = lib.flames.map { it.key }.sorted()
}

class SyncTest {
    private val a = "aaaaaaaaaaaaaaaa"
    private val b = "bbbbbbbbbbbbbbbb"
    private fun song(title: String, video: String = "") = Item("Vinka", title, video)

    @Test
    fun `reads the example of the contract`() {
        val text = """{"v":1,"device":"0123456789abcdef","records":[
  {"k":"flame","id":"vinka|pathetik","t":1766930000000,"by":"0123456789abcdef","d":{"artist":"Vinka","title":"Pathetik","video":"abc","on":true}},
  {"k":"playlist","id":"tribe/a","t":1766930000001,"by":"0123456789abcdef","gone":true}
]}"""
        val recs = SyncFile.parse(text)!!
        assertEquals(2, recs.size)
        assertEquals(1766930000000, recs[0].t)
        assertTrue(recs[0].flag("on"))
        assertTrue(recs[1].gone)
        val lib = Library(recs.associateBy { it.key })
        assertEquals(listOf("vinka|pathetik"), lib.flames.map { it.key })
        assertEquals("abc", lib.videoOf("vinka|pathetik"))
        assertTrue(lib.playlists.isEmpty())
        // réécrit puis relu : les mêmes lignes
        assertEquals(recs, SyncFile.parse(SyncFile.write("0123456789abcdef", recs)))
    }

    @Test
    fun `two devices agree`() {
        val cloud = FakeCloud()
        val pc = Device(a, cloud)
        val phone = Device(b, cloud)
        // avant toute connexion, chacun a déjà trié de son côté : chaque ligne porte sa vraie date
        pc.clock = 10; pc.apply(pc.edits.toggleFlame(pc.known, song("X")))
        pc.clock = 50; pc.apply(pc.edits.toggleFlame(pc.known, song("Y")))
        phone.clock = 5; phone.apply(phone.edits.toggleFlame(phone.known, song("Z")))
        phone.clock = 20; phone.apply(phone.edits.toggleFlame(phone.known, song("X")))
        phone.clock = 21; phone.apply(phone.edits.toggleFlame(phone.known, song("X"))) // rallumée puis éteinte
        assertEquals(22, phone.known.getValue(RecKey("flame", "vinka|x")).t.plus(1))

        pc.sync(100)
        phone.sync(110)
        pc.sync(120)
        // première rencontre : rien ne se perd, le plus récent gagne (X éteinte à 21 > allumée à 10)
        assertEquals(listOf("vinka|y", "vinka|z"), pc.flames())
        assertEquals(pc.flames(), phone.flames())
        assertEquals(pc.known, phone.known)
        // plus rien à dire : rien n'est renvoyé
        val writes = cloud.writes
        assertFalse(phone.sync(130).uploaded)
        assertFalse(pc.sync(140).uploaded)
        assertEquals(writes, cloud.writes)
        assertEquals(2, cloud.files.size)
    }

    @Test
    fun `a tombstone wins over an older line and does not come back`() {
        val cloud = FakeCloud()
        val pc = Device(a, cloud)
        val phone = Device(b, cloud)
        pc.clock = 10; pc.apply(pc.edits.markHeard(pc.known, "vinka|x"))
        pc.sync(20); phone.sync(30)
        assertTrue("vinka|x" in phone.lib.heard)
        phone.clock = 40; phone.apply(phone.edits.unmarkHeard(phone.known, "vinka|x"))
        phone.sync(50); pc.sync(60)
        assertFalse("vinka|x" in pc.lib.heard)
        // la ligne supprimée reste dans les deux fichiers
        assertTrue(cloud.files.values.all { SyncFile.parse(it.second)!!.single().gone })
        // un troisième appareil qui n'a que la vieille ligne ne la ressuscite pas
        val old = Device("cccccccccccccccc", cloud)
        old.known = mapOf(RecKey("heard", "vinka|x") to Rec.made("heard", "vinka|x", 10, a, JsonObject(emptyMap())))
        old.sync(70); pc.sync(80); phone.sync(90)
        assertFalse("vinka|x" in old.lib.heard)
        assertFalse("vinka|x" in pc.lib.heard)
        // recréée ensuite : elle revient partout
        pc.clock = 100; pc.apply(pc.edits.markHeard(pc.known, "vinka|x"))
        pc.sync(110); phone.sync(120)
        assertTrue("vinka|x" in phone.lib.heard)
    }

    @Test
    fun `a late clock does not lose a change`() {
        val cloud = FakeCloud()
        val pc = Device(a, cloud)
        val phone = Device(b, cloud)
        pc.clock = 1000; pc.apply(pc.edits.toggleFlame(pc.known, song("X")))
        pc.sync(1000)
        phone.sync(500) // l'horloge du téléphone retarde
        phone.clock = 501; phone.apply(phone.edits.toggleFlame(phone.known, song("X")))
        assertEquals(1001, phone.known.getValue(RecKey("flame", "vinka|x")).t)
        phone.sync(502); pc.sync(1100)
        assertTrue(pc.flames().isEmpty())
    }

    @Test
    fun `ties go to the greatest device whatever the order`() {
        fun r(by: String, on: Boolean) = Rec.made("flame", "x", 5, by, Fields.of("on" to on))
        assertEquals(b, Merge.news(emptyMap(), listOf(r(b, true), r(a, false))).single().by)
        assertEquals(b, Merge.news(emptyMap(), listOf(r(a, false), r(b, true))).single().by)
        // ce qu'on sait déjà n'est pas remplacé par son égal
        assertTrue(Merge.news(mapOf(RecKey("flame", "x") to r(b, true)), listOf(r(b, false), r(a, false))).isEmpty())
        assertEquals(b, Merge.news(mapOf(RecKey("flame", "x") to r(a, true)), listOf(r(b, false))).single().by)
        // ordre des textes, par caractère entier : « 10 » < « 9 », et U+FFFF < U+10000
        assertTrue(Texts.compare("10", "9") < 0)
        assertTrue(Texts.compare("\uFFFF", "\uD800\uDC00") < 0)
        assertTrue(Texts.compare("ab", "a") > 0)
    }

    @Test
    fun `keeps what it does not understand`() {
        val text = """{"v":1,"device":"cccccccccccccccc","futur":7,"records":[{"k":"futur","id":"1","t":5,"by":"c","d":{"q":[1,2.5,null,1e3]},"plus":{"x":1}},{"k":"flame","id":"vinka|x","t":5,"by":"c","d":{"artist":"Vinka","title":"X","video":"","on":true,"note":"a\"b\n"},"plus":true},{"k":"abîmé"},{"k":"style","id":"vinka","t":3,"by":"c","d":{"style":"Reggae/Dub|Techno|0.40"}},{"k":"map","id":"m","t":"5","by":"c","d":{}},{"k":"texte","id":"t","t":4.0,"by":"c","d":"brut"}]}"""
        val cloud = FakeCloud()
        cloud.files["z"] = "rustube-cccccccccccccccc.json" to text
        val phone = Device(b, cloud)
        phone.sync(10)
        // la ligne sans date lisible et la ligne abîmée sont ignorées, comme sur le PC
        assertEquals(4, phone.known.size)
        phone.clock = 20; phone.apply(phone.edits.toggleFlame(phone.known, song("X", "vid")))
        phone.sync(30)
        val mine = cloud.files.values.first { it.first == SyncFile.name(b) }.second
        // les genres et les champs inconnus repartent tels quels, nombres compris
        assertTrue(mine.contains("""{"k":"futur","id":"1","t":5,"by":"c","d":{"q":[1,2.5,null,1e3]},"plus":{"x":1}}"""), mine)
        assertTrue(mine.contains("""{"k":"style","id":"vinka","t":3,"by":"c","d":{"style":"Reggae/Dub|Techno|0.40"}}"""), mine)
        assertTrue(mine.contains("""{"k":"texte","id":"t","t":4.0,"by":"c","d":"brut"}"""), mine)
        val x = SyncFile.parse(mine)!!.first { it.k == "flame" }
        assertEquals(b, x.by)
        assertEquals(20, x.t)
        assertFalse(x.flag("on"))
        assertEquals("a\"b\n", x.text("note"))
        assertEquals("vid", x.text("video"))
        assertEquals(JsonPrimitive(true), x.raw["plus"])
        // le fichier de l'autre n'a pas été touché
        assertEquals(text, cloud.files.getValue("z").second)
    }

    @Test
    fun `ignores unreadable and newer files without touching them`() {
        assertNull(SyncFile.parse("<html>"))
        assertNull(SyncFile.parse(""))
        assertNull(SyncFile.parse("""{"v":2,"records":[]}"""))
        assertNull(SyncFile.parse("""{"records":[]}"""))
        assertNull(SyncFile.parse("""{"v":"1","records":[]}"""))
        assertNull(SyncFile.parse("""{"v":1}"""))
        assertNotNull(SyncFile.parse("""{"v":1.0,"records":[]}"""))
        val cloud = FakeCloud()
        cloud.files["n"] = "rustube-dddddddddddddddd.json" to """{"v":2,"records":[{"k":"heard","id":"x","t":1,"by":"d","d":{}}]}"""
        cloud.files["h"] = "rustube-eeeeeeeeeeeeeeee.json" to "<html>"
        cloud.files["o"] = "autre.json" to """{"v":1,"records":[{"k":"heard","id":"y","t":1,"by":"d","d":{}}]}"""
        cloud.files["m"] = "rustube-XYZ.json" to """{"v":1,"records":[{"k":"heard","id":"y","t":1,"by":"d","d":{}}]}"""
        val before = HashMap(cloud.files)
        val phone = Device(b, cloud)
        val out = phone.sync(10)
        assertEquals(0, out.read)
        assertEquals(2, out.skipped)
        assertTrue(phone.known.isEmpty())
        before.forEach { (id, f) -> assertEquals(f, cloud.files[id]) }
        assertEquals(5, cloud.files.size)
    }

    @Test
    fun `writes only its own file and finds it again`() {
        val cloud = FakeCloud()
        val phone = Device(b, cloud)
        phone.clock = 5; phone.apply(phone.edits.markHeard(phone.known, "k|1"))
        assertTrue(phone.sync(10).uploaded)
        val id = phone.state.fileId
        assertEquals(SyncFile.name(b), cloud.files.getValue(id).first)
        // une modification : envoi seul, sans relire les autres
        phone.clock = 20; phone.apply(phone.edits.markHeard(phone.known, "k|2"))
        cloud.files["o"] = "rustube-aaaaaaaaaaaaaaaa.json" to SyncFile.write(a, listOf(Rec.made("heard", "k|3", 1, a, JsonObject(emptyMap()))))
        val push = phone.sync(21, pull = false)
        assertTrue(push.uploaded && push.news.isEmpty())
        assertEquals(2, phone.known.size)
        phone.sync(30)
        assertEquals(3, phone.known.size)
        assertEquals(2, cloud.files.size)
        // la base du téléphone est perdue mais pas son nom : il retrouve tout dans son propre fichier
        val again = Device(b, cloud)
        again.sync(40)
        assertEquals(phone.known, again.known)
        assertEquals(id, again.state.fileId)
        assertEquals(2, cloud.files.size)
        // la base est perdue mais les réglages restent (nom et fichier connus) : il relit son fichier au lieu de l'écraser
        val emptied = Device(b, cloud)
        emptied.state = phone.state
        emptied.sync(45)
        assertEquals(phone.known, emptied.known)
        assertEquals(3, SyncFile.parse(cloud.files.getValue(id).second)!!.size)
        // son fichier a été effacé du Drive : il le recrée
        cloud.files.remove(id)
        phone.clock = 50; phone.apply(phone.edits.markHeard(phone.known, "k|4"))
        assertTrue(phone.sync(51, pull = false).uploaded)
        assertEquals(4, SyncFile.parse(cloud.files.getValue(phone.state.fileId).second)!!.size)
    }

    @Test
    fun `playlists travel whole`() {
        val cloud = FakeCloud()
        val pc = Device(a, cloud)
        val phone = Device(b, cloud)
        // une playlist faite sur le PC, avec un champ que le téléphone ne connaît pas
        val d = """{"name":"A","dir":"Tribe","couleur":"rouge","tracks":[{"artist":"Vinka","title":"Pathetik","duration":"3:42","video":"abc","bpm":150}]}"""
        pc.known = mapOf(RecKey("playlist", "tribe/a") to Rec.read(kotlinx.serialization.json.Json.parseToJsonElement("""{"k":"playlist","id":"tribe/a","t":100,"by":"$a","d":$d}"""))!!)
        pc.sync(110); phone.sync(120)
        val p = phone.lib.playlists.single()
        assertEquals(Triple("A", "Tribe", 1), Triple(p.name, p.dir, p.tracks.size))
        phone.clock = 130
        phone.apply(phone.edits.addToPlaylist(phone.known, p.id, Item("O.B.F", "Sixteen Tons of Pressure", "def", "4:01")))
        assertNull(phone.edits.addToPlaylist(phone.known, p.id, Item("Vinka", "PATHETIK (Official Video)")))
        phone.sync(140); pc.sync(150)
        val r = pc.known.getValue(RecKey("playlist", "tribe/a"))
        assertEquals("""{"tracks":[{"artist":"Vinka","title":"Pathetik","duration":"3:42","video":"abc","bpm":150},{"artist":"O.B.F","title":"Sixteen Tons of Pressure","duration":"4:01","video":"def"}],"name":"A","dir":"Tribe","couleur":"rouge"}""", r.d.toString())
        phone.clock = 160
        phone.apply(phone.edits.removeFromPlaylist(phone.known, p.id, "vinka|pathetik"))
        assertEquals(listOf("obf|sixteentonsofpressure"), phone.lib.playlists.single().tracks.map { it.key })
        // créée sur le téléphone : à la racine
        phone.apply(phone.edits.createPlaylist(phone.known, "  Soirée   d'été "))
        val made = phone.known.getValue(RecKey("playlist", "soirée d'été"))
        assertEquals("""{"name":"Soirée d'été","dir":"","tracks":[]}""", made.d.toString())
        for (bad in listOf("", "  ", "a/b", "a:b", ".caché", "fin.", "x".repeat(81))) {
            assertTrue(runCatching { phone.edits.createPlaylist(phone.known, bad) }.exceptionOrNull() is Refused, bad)
        }
        assertTrue(runCatching { phone.edits.createPlaylist(phone.known, "SOIRÉE d'été") }.exceptionOrNull() is Refused)
    }

    @Test
    fun `sorting home follows the desktop`() {
        val day = Library.DAY
        val now = 100 * day
        fun track(title: String, at: Long) = Rec.made("track", Keys.trackKey("Vinka", title), at, a, Fields.of("artist" to "Vinka", "title" to title, "video" to "v$title", "duration" to 222))
        val recs = listOf(
            track("Neuf", now - day), track("Vieux", now - 31 * day), track("Écouté", now - 2 * day), track("Flammé", now - 3 * day), track("Éteint", now - 4 * day),
            Rec.made("heard", "vinka|écouté", now, a, JsonObject(emptyMap())),
            Rec.made("flame", "vinka|flammé", now, a, Fields.of("artist" to "Vinka", "title" to "Flammé", "video" to "", "on" to true)),
            Rec.made("flame", "vinka|éteint", now, a, Fields.of("artist" to "Vinka", "title" to "Éteint", "video" to "", "on" to false)),
        )
        val lib = Library(recs.associateBy { it.key })
        assertEquals(listOf("Neuf", "Éteint"), lib.toSort(now).map { it.title })
        assertEquals("3:42", lib.tracks.first().duration)
        assertEquals(listOf("Flammé"), lib.flames.map { it.title })
        // la flamme ne connaît pas la vidéo, le téléchargement si
        assertEquals("vFlammé", lib.videoOf("vinka|flammé"))
    }

    @Test
    fun `flames keep their first name and learn the video`() {
        val e = Edits(b) { 50 }
        var known = emptyMap<RecKey, Rec>()
        val on = e.toggleFlame(known, Item("Vinka", "Pathetik"))
        known = known + (on.key to on)
        assertEquals(Triple("Vinka", "Pathetik", ""), Triple(on.text("artist"), on.text("title"), on.text("video")))
        val off = e.toggleFlame(known, Item("VINKA", "Pathetik (Official Video)", "abc"))
        assertEquals(on.key, off.key)
        assertEquals(listOf("Vinka", "Pathetik", "abc", "false", "51"), listOf(off.text("artist"), off.text("title"), off.text("video"), off.flag("on").toString(), off.t.toString()))
        known = known + (off.key to off)
        val back = e.toggleFlame(known, Item("Vinka", "Pathetik"))
        assertTrue(back.flag("on"))
        assertEquals("abc", back.text("video"))
    }

    @Test
    fun `device names and durations`() {
        val d = SyncFile.newDevice()
        assertTrue(Regex("[0-9a-f]{16}").matches(d))
        assertEquals(d, SyncFile.device(SyncFile.name(d)))
        assertNull(SyncFile.device("rustube-0123456789ABCDEF.json"))
        assertNull(SyncFile.device("rustube-0123456789abcdef.json.bak"))
        assertEquals(222, Durations.seconds("3:42"))
        assertEquals(3723, Durations.seconds("1:02:03"))
        assertEquals(0, Durations.seconds("abc"))
        assertEquals("1:02:03", Durations.show(3723))
        assertEquals("", Durations.show(0))
    }
}
