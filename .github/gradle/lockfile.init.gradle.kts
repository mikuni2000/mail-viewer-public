// CI 専用: 本番 JAR に入る依存の一覧を gradle.lockfile に書き出し、Trivy の脆弱性検査と SBOM の対象にする。
// JAR を直接検査すると約 1 GB の Java DB が必要になるため、この方法を使う。lockfile はコミットしない。
allprojects {
    configurations.matching { it.name == "productionRuntimeClasspath" }.configureEach {
        resolutionStrategy.activateDependencyLocking()
    }
}
