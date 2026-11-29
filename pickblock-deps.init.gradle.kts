allprojects {
    afterEvaluate {
        dependencies.add("compileOnly", files("lib/CraftTweaker2-1.12-4.1.20.715.jar"))
        dependencies.add("compileOnly", files("lib/playeranimator-1.12.2-1.0.2-rc1-1.12.2.jar"))
    }
}
