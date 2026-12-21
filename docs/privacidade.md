# Privacidade e dados no aparelho

[Início](../README.md) · [Segurança](../SECURITY.md)

## O que sai do aparelho

Ao entrar com a USP, o aplicativo abre a página institucional em uma janela web incorporada. O fluxo de acesso aceita `edisciplinas.usp.br` e `idpcafe.usp.br` via HTTPS. A senha é preenchida na página da USP. O código do app não lê os campos de senha nem guarda a senha da conta. Uma janela incorporada não tem o mesmo isolamento de um navegador externo: instale apenas compilações em que você confia.

O app usa a sessão para consultar o Moodle diretamente, inclusive nas verificações de novidades. Quando você envia uma atividade, o texto e os arquivos selecionados são enviados ao Moodle. Não há servidor intermediário do projeto, SDK de anúncios ou telemetria própria. O portal e os serviços de identidade têm suas próprias políticas de registro e retenção.

A consulta de atualização do aplicativo usa a API pública do GitHub. Ela não envia a sessão da USP, dados acadêmicos nem a versão instalada: a comparação ocorre no aparelho. O GitHub recebe dados de conexão, como o endereço IP. Em **Ajustes → Atualizações**, você pode desativar a verificação automática e consultar manualmente. O botão da nova versão abre a página da release; o aplicativo não instala pacotes.

Ao abrir um link externo, o site de destino pode receber informações de rede, como seu endereço IP. Nos links externos do PDF, o app pede confirmação antes de abrir a página em um perfil web separado.

## O que fica no aparelho

| Dado | Tratamento |
| --- | --- |
| Acesso | O token de acesso fica protegido por AES-GCM com chave no Android Keystore. O token privado adicional do protocolo não é salvo. A janela web pode manter cookies da sessão. |
| Disciplinas e documentos | Há índices e cache de leitura no espaço privado do app. O sistema pode remover itens do cache. O app pode criar arquivos temporários de trabalho durante leitura e exportação. |
| Preferências e avisos | O app mantém escolhas de interface, favoritos, regras de acompanhamento, novidades e registros de cópias verificadas. Os avisos podem mostrar títulos de materiais. Confira a visibilidade das notificações na tela bloqueada. |
| Agenda local | A importação guarda identificadores, títulos, disciplinas, horários e indicação de dia inteiro em um arquivo privado, sem copiar a agenda original, a URL de assinatura ou as descrições. |
| Downloads | Cópias exportadas ficam no destino escolhido, que pode inclusive ser um provedor de nuvem. O registro interno não guarda o caminho do arquivo. |

O manifesto desativa o backup automático do aplicativo. Isso não impede que o provedor escolhido para um download sincronize as cópias exportadas.

## Como remover os dados

Em **Ajustes → Conta USP → Opções da conta**, escolha **Sair neste aparelho**. Isso limpa a sessão local e os dados da conta gerenciados pelo app. Não revoga o acesso no servidor. Em caso de perda do aparelho, consulte a administração da plataforma sobre revogação de sessões.

Use **Apagar agenda local** no modo local para excluir os eventos importados. Remova os downloads diretamente no gerenciador de arquivos ou no provedor escolhido. Para apagar também as preferências locais, limpe o armazenamento do aplicativo nas configurações do Android.

## Permissões

O app usa internet e consulta o estado da rede. Pode pedir autorização para publicar notificações e usa a permissão de inicialização para manter verificações agendadas após reiniciar o aparelho. A seleção de arquivos é feita pelo Android, sem acesso geral ao armazenamento.
