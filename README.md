<p align="center"><img src="docs/icone.png" width="96" alt="Ícone do eDisciplinas"></p>

<h1 align="center">enhancedDisciplinas</h1>

<p align="center">Um cliente Android independente para o <a href="https://edisciplinas.usp.br/">e-Disciplinas da USP</a>.</p>

<p align="center"><a href="https://github.com/TchelloSimis/enhancedDisciplinas/releases/download/v1.0.0-beta.5/eDisciplinas-1.0.0-beta.5.apk"><strong>Baixar o APK · 1.0 beta 5</strong></a>　·　<a href="docs/guia.md">Guia de uso</a>　·　<a href="docs/privacidade.md">Privacidade</a>　·　<a href="CONTRIBUTING.md">Contribuir</a></p>

Em **Ajustes → Tema**, escolha **Sistema**, **Claro** ou **Escuro**. Em **Atualizações**, consulte versões estáveis do GitHub ou desative a busca automática.

O professor trocou a lista de exercícios depois que você baixou o PDF? O **eDisciplinas** avisa quando identifica uma nova versão e mostra se a cópia que você salvou ficou para trás. Você também pode acompanhar só o tópico de listas, sem receber um aviso a cada publicação de notas de aula.

<p align="center">
  <img src="docs/capturas/hoje.png" width="31%" alt="Hoje: arquivos, tarefas, fóruns e próximas datas">
  <img src="docs/capturas/tarefas.png" width="31%" alt="Lista de tarefas com prazo e disciplina, aberta por cima de Hoje">
  <img src="docs/capturas/biblioteca.png" width="31%" alt="Biblioteca com busca, abas Tudo e Salvos e materiais por disciplina">
</p>

## Primeiros passos

1. Em um aparelho com **Android 12 ou posterior**, baixe o APK da versão mais recente na [página de versões](https://github.com/TchelloSimis/enhancedDisciplinas/releases). O Android pode pedir autorização para instalar pelo navegador ou gerenciador de arquivos.
2. Abra **eDisciplinas** e escolha **Explorar sem entrar** para conhecer o app com dados de exemplo. Para acessar suas turmas, toque em **Entrar com a USP**.
3. Em **Disciplinas**, abra as opções da turma. Escolha o que deve aparecer em **Hoje** e ative o sino só para o que merece uma notificação.

Este projeto não é desenvolvido nem mantido pela USP. Em caso de dúvida sobre uma entrega, nota ou prazo, confira o registro no portal institucional.

## Durante o semestre

| Onde | O que você pode fazer |
| --- | --- |
| **Hoje** | Consultar prazos e novidades. Toque em Arquivos, Tarefas ou Fóruns para ir do resumo ao conteúdo da disciplina. |
| **Disciplinas** | Alternar entre semestres, abrir seções, consultar notas e fóruns, conferir correções e enviar atividades compatíveis. |
| **Biblioteca** | Buscar por título, abrir materiais por turma e marcar favoritos. O marcador organiza **Salvos**. O botão de download grava uma cópia no local escolhido. |
| **Ajustes** | Rever avisos por turma e tópico, conferir restrições de bateria ou importar uma agenda `.ics` no modo local. |

<p align="center">
  <img src="docs/capturas/imagem.png" width="31%" alt="Diagrama de uma aula no leitor de imagens">
  <img src="docs/capturas/topicos.png" width="31%" alt="Avisos ativados só para listas de exercícios e tópicos novos">
  <img src="docs/capturas/bateria.png" width="31%" alt="Aviso de economia de bateria no tema escuro">
</p>

O leitor de PDF tem rolagem contínua, zoom, salto de página, pesquisa e links. Os recursos de texto dependem do documento e da versão do Android. As notificações dependem de verificações periódicas, não de entrega instantânea.

[Ver todas as capturas](docs/galeria.md) · As turmas e os materiais das imagens são fictícios.

## Para quem desenvolve

O app é escrito em Kotlin com Jetpack Compose e Material 3. Não é preciso configurar um servidor nem fornecer uma conta USP para compilar, testar ou usar a demonstração.

Com JDK 17 e Android SDK 36 configurados:

```sh
git clone https://github.com/TchelloSimis/enhancedDisciplinas.git
cd enhancedDisciplinas
./gradlew :app:testReleaseUnitTest :app:assembleDebug
```

O APK de desenvolvimento fica em `app/build/outputs/apk/debug/app-debug.apk`. No Windows, use `gradlew.bat`. Veja [compilação e arquitetura](docs/desenvolvimento.md), [histórico de versões](CHANGELOG.md) e [como comunicar uma falha de segurança](SECURITY.md).

## Licença

Código original sob a [licença MIT](LICENSE). As [dependências](docs/terceiros.md) mantêm suas respectivas licenças. A licença não abrange marcas da universidade nem materiais didáticos acessados por meio do app.