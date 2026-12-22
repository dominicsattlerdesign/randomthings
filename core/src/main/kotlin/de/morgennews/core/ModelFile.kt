package de.morgennews.core

/** Eine Datei eines Sprachpakets. Größe und Prüfsumme gelten für die entpackte Datei. */
data class ModelFile(val pair: String, val name: String, val url: String, val downloadBytes: Long, val bytes: Long, val sha256: String) {
    companion object {
        val all: List<ModelFile> by lazy {
            Glossary.resource("modelle.tsv").bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
                val f = line.split('\t')
                ModelFile(f[0], f[1], f[2], f[3].toLong(), f[4].toLong(), f[5])
            }
        }

        /** Weg ins Deutsche: direkt oder über Englisch. `null`, wenn es für die Sprache kein Paket gibt. */
        fun route(from: String): List<String>? {
            val pairs = all.mapTo(HashSet()) { it.pair }
            return listOf(listOf("$from-de"), listOf("$from-en", "en-de")).firstOrNull { pairs.containsAll(it) }
        }
    }
}
