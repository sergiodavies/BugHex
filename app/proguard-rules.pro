# The engine loads Mzinga's DefaultEngineConfig.xml as a Java resource; keep the class it is
# loaded relative to, and the resource itself is kept by AGP's Java-resource merging.
-keep class io.github.sergiodavies.bughex.engine.ai.EngineConfig { *; }
