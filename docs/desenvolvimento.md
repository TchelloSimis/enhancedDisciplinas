# Compilação e arquitetura

[Início](../README.md) · [Como contribuir](../CONTRIBUTING.md)

## Preparação

Use JDK 17, Android SDK Platform 36 e as ferramentas de compilação do Android. Abra a raiz no Android Studio ou defina `ANDROID_HOME` e `JAVA_HOME` no terminal. O Gradle Wrapper baixa o Gradle 8.9 na primeira execução e verifica o SHA-256 da distribuição. As dependências vêm dos repositórios declarados em [settings.gradle.kts](../settings.gradle.kts).

```sh
./gradlew --version
./gradlew :app:testReleaseUnitTest :app:lintVitalRelease :app:assembleRelease
./gradlew :app:assembleDebug
```

No Windows, troque `./gradlew` por `gradlew.bat`. Para uma instalação local em um emulador Android 12 ou mais recente, use `./gradlew :app:installDebug`. Abra **Explorar sem entrar**. A demonstração usa um catálogo local e não reproduz todas as operações do Moodle.

| Variante | Identificador | Arquivo em `app/build/outputs/apk/` |
| --- | --- | --- |
| Desenvolvimento | `com.tchello.edisciplinas.debug` | `debug/app-debug.apk` |
| Distribuição | `com.tchello.edisciplinas` | `release/app-release-unsigned.apk` |

O projeto gera o APK de distribuição **sem assinatura**. Para distribuir uma compilação própria, use uma chave sua e siga a [documentação de assinatura do Android](https://developer.android.com/studio/publish/app-signing?hl=pt-br). Uma assinatura diferente não substitui o APK do projeto. A chave de distribuição não faz parte do Git nem dos testes automatizados.

## Mapa do código

O código fica em [`app/src/main/java/com/tchello/edisciplinas`](../app/src/main/java/com/tchello/edisciplinas).

| Área | Responsabilidade |
| --- | --- |
| `MainActivity.kt`, `Study.kt` e `Campus.kt` | Ciclo de vida, catálogo, sessão ativa e atualização das turmas. |
| `auth/` | Origens institucionais permitidas, SSO móvel e armazenamento da sessão. |
| `moodle/` | Chamadas HTTP, interpretação das respostas do Moodle, atividades, fóruns e notas. |
| `ui/` | Telas Compose, navegação, acompanhamento e leitores de documentos. |
| `CourseJob.kt`, `WatchStore.kt` e `Tracking.kt` | Verificações periódicas, preferências e comparação com a consulta anterior. |
| `FileShelf.kt` e `SavedCopies.kt` | Cache privado de leitura e comparação de versões de downloads explícitos. |
| `CalendarFile.kt` e `LocalAgenda.kt` | Leitura de calendário iCalendar e persistência local. |

## Verificação

Os [testes unitários](../app/src/test/java/com/tchello/edisciplinas) usam entradas sintéticas. O relatório HTML é gerado em `app/build/reports/tests/testReleaseUnitTest/index.html`. A automação executa os testes, as verificações críticas de publicação (`lintVitalRelease`) e o empacotamento sem chave de distribuição. Essa etapa não equivale ao lint completo nem testa um login institucional.

Para alterações de interface, confira tema claro e escuro, fonte ampliada e o botão Voltar. Para mudanças no Moodle, inclua também uma resposta parcial ou inválida e verifique o comportamento sem rede. Não use uma conta real em testes automatizados.
