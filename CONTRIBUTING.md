# Como contribuir

Antes de abrir uma issue, procure um relato parecido. Para um erro, inclua a versão do eDisciplinas, a versão do Android, o que fez, o que esperava e o que aconteceu. Se puder, reproduza pelo modo **Explorar sem entrar**.

**Não publique dados acadêmicos ou de acesso.** Troque nomes, códigos reais de turma, notas e prazos por exemplos. Não anexe respostas brutas do Moodle, logs de login, links privados, arquivos de calendário ou capturas com dados de terceiros. Para questões de segurança, use o [canal privado](SECURITY.md).

## Propor uma mudança

1. Faça um fork e crie uma branch a partir de `main`.
2. Siga o [guia de desenvolvimento](docs/desenvolvimento.md). Mantenha a mudança focada e a interface em português do Brasil.
3. Se for uma correção, inclua um teste que reproduza o erro com dados inventados. Não inclua segredos nem dependa de uma conta USP.
4. Execute `./gradlew :app:testReleaseUnitTest :app:lintVitalRelease :app:assembleRelease` e `git diff --check`.
5. Abra um pull request descrevendo o efeito para quem usa o app, os testes executados e o que ficou sem validação. Em mudanças visuais, inclua imagens com dados fictícios.

Ao contribuir, você concorda que seu código original seja distribuído sob a [licença MIT](LICENSE).
