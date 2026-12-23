package santa

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}

import scala.collection.JavaConverters._

import io.circe.Json

class ScriptRuleTest extends munit.FunSuite {
  import ScriptRule._

  /** A bare box: value, tree, creation height, no tokens, the registers, a transaction id and an index. */
  private def box(tree: String, height: String = "01", registers: String = "00"): String =
    "c0843d" + tree + height + "00" + registers + "00" * 32 + "00"

  private def entry(name: String, hex: String, refused: Boolean, kind: String = "Box"): Json = Json.obj(Seq(
    "name" -> Json.fromString(name), "kind" -> Json.fromString(kind), "source" -> Json.fromString("santa:test"),
    "bytes_hex" -> Json.fromString(hex)) ++ (if (refused) Seq("error" -> Json.fromString("errored")) else Nil) ++ Seq(
    "version" -> Json.obj("activated" -> Json.fromInt(3), "ergoTree" -> Json.fromInt(3))): _*)

  private def envelope(op: String, entries: Seq[Json], extra: (String, Json)*): Json = Json.obj(Seq(
    "schema" -> Json.fromString("santa-wire/v1"), "op" -> Json.fromString(op),
    "blessed_by" -> Json.fromString("jvm:test")) ++ extra ++ Seq("entries" -> Json.fromValues(entries)): _*)

  private val taken    = entry("taken#0", box("0008d3"), refused = false)
  private val opcode   = entry("unknown-opcode#1", box("00d1fd"), refused = true)
  private val height   = entry("height-above-int-max#2", box("0008d3", height = "8080808008"), refused = true)
  private val version4 = entry("tree-version-4#3", box("0c0208d3"), refused = true)

  private def read(p: Path): Json =
    io.circe.parser.parse(new String(Files.readAllBytes(p), UTF_8)).fold(e => fail(s"$p: $e"), identity)
  private def entriesOf(env: Json): Vector[Json] =
    env.hcursor.get[Vector[Json]]("entries").fold(e => fail(s"$e"), identity)
  private def text(e: Json, field: String): String = e.hcursor.get[String](field).fold(e => fail(s"$e"), identity)
  private def isMarked(env: Json): Boolean = env.hcursor.get[Boolean]("script_rule").toOption.contains(true)
  private def keys(env: Json): Seq[String] = env.asObject.fold(Seq.empty[String])(_.keys.toSeq)

  test("the script at fault: read, written back, or nested in the box of a register or a constant") {
    val writtenBack = entry("zero-item-tuple-type", box("00d19360006000"), refused = true) // read, then not writable
    val nested      = entry("nested-in-r4", box("0008d3", registers = "0163" + box("00d1fd")), refused = true)
    val constant    = entry("box-constant", "63" + box("00d1fd"), refused = true, kind = "Constant")
    Seq(opcode, version4, writtenBack, nested, constant).foreach(e => assert(isScriptRefusal(e), text(e, "name")))
  }

  test("nothing to do with a script: no refusal, a creation height, a tree that is the object itself") {
    val constant = entry("box-constant", "63" + box("0008d3", height = "8080808008"), refused = true, kind = "Constant")
    val tree     = entry("unsized-tree", "00d1fd", refused = true, kind = "ErgoTree")
    Seq(taken, height, constant, tree).foreach(e => assert(!isScriptRefusal(e), text(e, "name")))
  }

  test("a mixed envelope is written as two files, each with its entries' names and order") {
    assertEquals(files("Box.x", envelope("Box.x", Seq(opcode, taken, height, version4))), Seq(
      "Box.x" -> envelope("Box.x", Seq(taken, height)),
      "Box.x_script_refusals" ->
        envelope("Box.x_script_refusals", Seq(opcode, version4), "script_rule" -> Json.True)))
  }

  test("script refusals alone stay in their file; the marker comes after activation_rule") {
    val Seq((op, env)) = files("Box.x", envelope("Box.x", Seq(version4), "activation_rule" -> Json.True))
    assertEquals(op, "Box.x")
    assertEquals(keys(env), Seq("schema", "op", "blessed_by", "activation_rule", "script_rule", "entries"))
    assert(isMarked(env))
  }

  test("an envelope without one is written as it is, and so is another tier's") {
    val plain = envelope("Box.x", Seq(taken, height))
    val eval  = envelope("Box.x", Seq(taken, opcode)).mapObject(_.add("schema", Json.fromString("santa-eval/v2")))
    Seq(plain, eval).foreach(env => assertEquals(files("Box.x", env), Seq("Box.x" -> env)))
  }

  test("the blessers' writer writes both files, and refuses an op whose file the split would take") {
    val dir   = Files.createTempDirectory("santa-script-rule")
    val mixed = envelope("Box.x", Seq(opcode, taken))
    try {
      SpecExtract.writeStaging("ScriptRuleTest", Map("Box.x" -> mixed), dir)
      val written = dir.toFile.listFiles.toSeq.map(p => p.getName.stripSuffix(".json") -> read(p.toPath)).sortBy(_._1)
      assertEquals(written, files("Box.x", mixed))
      intercept[RuntimeException](SpecExtract.writeStaging("ScriptRuleTest",
        Map("Box.x" -> mixed, s"Box.x$Suffix" -> envelope(s"Box.x$Suffix", Seq(taken))), dir))
    } finally {
      dir.toFile.listFiles.foreach(_.delete())
      Files.delete(dir)
    }
  }

  test("no answer without a complete trace, or for a blessed refusal the reference takes") {
    def thrown(frames: Int): Throwable = {
      val t = new RuntimeException(s"$frames frames")
      t.setStackTrace(Array.fill(frames)(new StackTraceElement("a.B", "c", null, 1)))
      t
    }
    assert(!insideScript(thrown(1023)))
    Seq(0, 1024).foreach(n => intercept[RuntimeException](insideScript(thrown(n))))
    intercept[RuntimeException](isScriptRefusal(entry("taken#0", box("0008d3"), refused = true)))
  }

  // Asks the reference again about every committed refusal of a kind that can hold a script. An ungated build cannot
  // read a block section and skips those.
  test("the corpus: a file is marked when its entries are script refusals, and only then") {
    val root   = Paths.get("..", "vectors", "wire")
    val stream = Files.walk(root)
    val corpus =
      try stream.iterator.asScala.filter(_.toString.endsWith(".json")).toVector.sorted
        .map(p => root.relativize(p).toString.replace('\\', '/') -> read(p)).toMap
      finally stream.close()
    val wrong = for {
      (file, env) <- corpus.toVector.sortBy(_._1)
      e           <- entriesOf(env)
      if WireCanonicalize.supports(text(e, "kind")) && isScriptRefusal(e) != isMarked(env)
    } yield s"$file ${text(e, "name")}"
    assertEquals(wrong.mkString("\n"), "")

    val split = corpus.keySet.filter(_.endsWith(s"$Suffix.json"))
    assert(split.nonEmpty)
    split.foreach { file =>
      val origin = corpus.getOrElse(file.stripSuffix(s"$Suffix.json") + ".json", fail(s"$file: nothing beside it"))
      val both   = entriesOf(origin).map(text(_, "name")).intersect(entriesOf(corpus(file)).map(text(_, "name")))
      assertEquals(both, Vector.empty[String], s"$file repeats entries of the file it was split from")
    }
  }
}
