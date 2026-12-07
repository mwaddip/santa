package santa

// Authored eval vectors — `Global.serialize` rejects an empty collection whose runtime class
// mismatches the static type (`Coll[Int]` where `Coll[Byte]` or `Coll[Boolean]` is declared).
//
// The JVM's `CoreDataSerializer.serialize` arm for SColl (`CoreDataSerializer.scala:57-68`)
// writes `coll.length` (`w.putUShort(coll.length)`) first and then casts `coll.toArray` to
// `Array[Byte]` or `Array[Boolean]` even when `len == 0`, so an empty `Coll[Int]()` under static
// `Coll[Byte]` or `Coll[Boolean]` still throws `ClassCastException`. By contrast, non-Byte/non-Boolean
// `SColl` branches read `coll.toArray` and iterate its length without casting to a specialized
// primitive array, so empty wrong-class collections under static `Coll[Int]` serialize as `Coll(0)`.
//
// The trees are hand-crafted: the Scala compiler rejects `if (false) Coll[Byte]() else Coll[Int]()`
// because both branches must have the same type, but the JVM's tree reader accepts the mismatched
// types and the serializer errors at runtime.

import io.circe.Json

object AuthoredEvalSerializeRuntimeClassEmptyWrongElem {
  val Op     = "Global.serialize_runtime_class_empty_wrong_elem"
  val Source = "santa:authored-serialize-runtime-class-empty-wrong-elem"
  val Stamp = "jvm:sigma-state-6.0.7"
  private val V3: Byte = 3

  private val dummyInput: Json =
    Json.obj("kind" -> Json.fromString("Int"), "value" -> Json.fromInt(0))

  /** (id, slug, tree, accepts, what) - five rows: A (Coll[Byte] static, Coll[Int] runtime,
    * empty), B (Coll[Boolean] static, Coll[Int] runtime, empty), C (non-empty control),
    * D (Coll[Int] static, Coll[Long] runtime, empty control), E (Coll[Int] static, Coll[Byte]
    * runtime, empty control). */
  private val rows: Seq[(String, String, String, Boolean, String)] = Seq(
    ("A", "static_coll_byte_runtime_coll_int_empty", "0b0cdc6a03dd019501000e001000", false,
      "`Global.serialize(if (false) Coll[Byte]() else Coll[Int]())` - an empty collection of the " +
      "wrong runtime class. STATIC TYPE: `Coll[Byte]`; RUNTIME VALUE: `Coll[Int]()` (empty). " +
      "REFUSED (`ClassCastException: class [I cannot be cast to class [B`). The JVM casts the " +
      "backing array to `Array[Byte]` regardless of item count, catching implementations whose " +
      "element-kind checks pass vacuously on an empty collection. **SEPARATING: empty wrong-class " +
      "collection.**"),
    ("B", "static_coll_boolean_runtime_coll_int_empty", "0b0cdc6a03dd019501000d001000", false,
      "`Global.serialize(if (false) Coll[Boolean]() else Coll[Int]())` - same shape, Boolean " +
      "static type. STATIC TYPE: `Coll[Boolean]`; RUNTIME VALUE: `Coll[Int]()` (empty). " +
      "REFUSED (`ClassCastException: class [I cannot be cast to class [Z`). Same root cause as " +
      "A: the JVM casts the backing array to `Array[Boolean]` regardless of item count. " +
      "**SEPARATING: empty wrong-class collection at Boolean element type.**"),
    ("C", "static_coll_byte_runtime_coll_int_nonempty", "0b0edc6a03dd019501000e001003020406", false,
      "`Global.serialize(if (false) Coll[Byte]() else Coll[Int](1, 2, 3))` - non-empty runtime " +
      "value. STATIC TYPE: `Coll[Byte]`; RUNTIME VALUE: `Coll[Int](1, 2, 3)`. REFUSED: " +
      "wrong-class cast during serialization. CONTROL: non-empty companion to A."),
    ("D", "static_coll_int_runtime_coll_long_empty", "0b0cdc6a03dd0195010010001100", true,
      "`Global.serialize(if (false) Coll[Int]() else Coll[Long]())` - empty wrong-class collection " +
      "under static Coll[Int] (non-Byte, non-Boolean). Unlike SByte/SBoolean, CoreDataSerializer.serialize " +
      "(CoreDataSerializer.scala:63-68) reads `coll.toArray` and iterates its length without casting " +
      "to `Array[Byte]` or `Array[Boolean]`, so an empty Coll[Long]() serializes as Coll(0) @42. " +
      "CONTROL: catches implementations that reject all empty wrong-class collections instead of " +
      "only Coll[Byte]/Coll[Boolean]."),
    ("E", "static_coll_int_runtime_coll_byte_empty", "0b0cdc6a03dd0195010010000e00", true,
      "`Global.serialize(if (false) Coll[Int]() else Coll[Byte]())` - empty Coll[Byte]() under static " +
      "Coll[Int]. Serializes as Coll(0) @42 because the non-Byte/non-Boolean SColl branch does not cast " +
      "the backing array. CONTROL: symmetric companion to A."))

  def extract(): Map[String, Json] = {
    val entries = rows.zipWithIndex.map { case ((id, slug, tree, accepts, what), i) =>
      val name = s"$slug-${if (accepts) "accept" else "errored"}#$i"
      val script = s"[$id] $what"
      if (accepts) SpecExtract.authoredEntry(Op, script, tree, name, dummyInput, V3)
      else SpecExtract.authoredRejectEntry(Op, script, tree, name, dummyInput, V3)
    }
    Map(Op -> SpecExtract.authoredEnvelope(Op, entries, Source).mapObject(_.add("blessed_by", Json.fromString(Stamp))))
  }

  def writeVectors(outDir: java.nio.file.Path): Unit =
    SpecExtract.writeStaging("AuthoredEvalSerializeRuntimeClassEmptyWrongElem", extract(), outDir)
}
