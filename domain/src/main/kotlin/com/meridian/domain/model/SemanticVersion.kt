package com.meridian.domain.model

/**
 * A release version: `major.minor.patch`, with an optional pre-release such as `-beta.2`. A leading `v` and any `+build`
 * suffix are ignored. Versions order by their numbers, and a pre-release sorts before the release it leads to.
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: List<String> = emptyList(),
) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int {
        val core = compareValues(major, other.major)
            .takeIf { it != 0 }
            ?: compareValues(minor, other.minor).takeIf { it != 0 }
            ?: compareValues(patch, other.patch)
        return if (core != 0) core else comparePreRelease(preRelease, other.preRelease)
    }

    companion object {
        /** Reads a tag such as `v1.2.0` or `1.2`, or null when it is not a version. */
        fun parse(text: String): SemanticVersion? {
            val body = text.trim().removePrefix("v").removePrefix("V").substringBefore('+')
            val preRelease = if ('-' in body) body.substringAfter('-').split('.') else emptyList()
            if (preRelease.any { it.isEmpty() }) return null
            val numbers = body.substringBefore('-').split('.')
            if (numbers.size !in 1..3) return null
            val parts = numbers.map { part -> part.toIntOrNull()?.takeIf { it >= 0 } ?: return null }
            return SemanticVersion(
                major = parts[0],
                minor = parts.getOrElse(1) { 0 },
                patch = parts.getOrElse(2) { 0 },
                preRelease = preRelease,
            )
        }

        private fun comparePreRelease(left: List<String>, right: List<String>): Int {
            if (left.isEmpty() && right.isEmpty()) return 0
            if (left.isEmpty()) return 1
            if (right.isEmpty()) return -1
            for (index in 0 until minOf(left.size, right.size)) {
                val order = comparePart(left[index], right[index])
                if (order != 0) return order
            }
            return left.size.compareTo(right.size)
        }

        /** Numeric identifiers compare as numbers and sort before text ones; text compares as text. */
        private fun comparePart(left: String, right: String): Int {
            val leftNumber = left.toIntOrNull()
            val rightNumber = right.toIntOrNull()
            return when {
                leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
                leftNumber != null -> -1
                rightNumber != null -> 1
                else -> left.compareTo(right)
            }
        }
    }
}
