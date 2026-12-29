# Componentes de terceiros

A [licença MIT do projeto](../LICENSE) se aplica ao código original. As bibliotecas continuam sob as respectivas licenças.

| Componente | Uso | Licença |
| --- | --- | --- |
| Kotlin e bibliotecas AndroidX, incluindo Jetpack Compose, Material 3, Activity e Lifecycle | Aplicativo Android | [Apache 2.0](licencas/Apache-2.0.txt) |
| Material Icons Rounded (AndroidX) e Material Symbols Rounded (Google) | Ícones de ações, navegação e notificações adaptados em Tchello Icons 0.2.2 | [Apache 2.0 e atribuições incluídas no aplicativo](../app/src/main/assets/licenses/tchello-icons.txt) |
| [jsoup](https://jsoup.org/) | Interpretação de conteúdo HTML | [MIT, Jonathan Hedley](licencas/jsoup-MIT.txt) |
| Gradle Wrapper e Android Gradle Plugin | Compilação | [Apache 2.0](licencas/Apache-2.0.txt) |
| JUnit 4 e JSON-java | Apenas testes | [EPL 1.0](https://github.com/junit-team/junit4/blob/main/LICENSE-junit.txt) e [licença do JSON-java](https://github.com/stleary/JSON-java/blob/master/LICENSE) |

As dependências diretas e suas versões estão em [app/build.gradle.kts](../app/build.gradle.kts) e [build.gradle.kts](../build.gradle.kts). Para inspecionar as dependências transitivas da versão distribuída, execute `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`.

O eDisciplinas é um cliente independente. O nome e as marcas da USP e do Moodle pertencem aos respectivos titulares. O projeto não distribui o conteúdo das disciplinas.
