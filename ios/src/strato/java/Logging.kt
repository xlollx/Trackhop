package java.util.logging

enum class Level { OFF }
class Logger private constructor() { var level: Level? = null; companion object { fun getLogger(name: String) = Logger() } }
