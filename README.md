# Pasta de Louvor – Vasos de Bênção

Aplicativo nativo Android para consulta de músicas e organização de cultos. Interface em português do Brasil, com tema claro e escuro. Android 8 ou superior.

## Uso pelo grupo

- O responsável pelo grupo entra diretamente com a sua conta Google previamente designada como líder no servidor. Depois atualiza o catálogo e cadastra as músicas com título, tom, letra, cifras entre colchetes, intérprete e anotações.
- Para preparar um culto, abra Repertórios, escolha a data no calendário e inclua as músicas na ordem desejada. Defina o tom de cada música. Compartilhe o repertório pelo menu de compartilhamento do Android, escolhendo WhatsApp.
- Os integrantes tocam em Continuar com Google e entram diretamente, sem convite nem aprovação manual. Qualquer conta Google confirmada no aplicativo pode consultar o catálogo, mas somente o líder pode editar. As favoritas são pessoais e ficam no aparelho por conta.
- Após sincronizar, o catálogo salvo pode ser lido offline. Para publicar alterações é preciso estar conectado com uma conta de líder. Se a publicação falhar, o formulário permanece aberto para uma nova tentativa.
- Em um repertório, toque em Iniciar culto para entrar no modo palco. Use os botões fixos para ajustar o tom, o tamanho do texto e a rolagem. Toque em Próxima para continuar com a próxima música na ordem do culto.

Cadastre apenas conteúdo que o grupo tem autorização para utilizar. A pasta começa vazia; os dois exemplos fictícios históricos foram removidos do servidor e são filtrados no cache.

## Encontrar louvores

Na tela inicial ou em Músicas, toque em **Buscar louvores online**. Informe o título ou cantor; a busca consulta os metadados públicos da MusicBrainz e oferece pesquisa no YouTube. A base não fornece letras ou cifras. O líder pode selecionar um resultado, conferir o tom, escolher a categoria e importar um TXT/PDF autorizado ou informar um link de vídeo oficial. Músicas somente com link deixam explícito que a letra não está disponível. Não é necessário cadastrar tudo manualmente.

## Continuar com Google: configuração obrigatória

O provedor Google do Supabase está habilitado, mas o OAuth nativo requer um cliente do tipo Android no mesmo projeto Google Cloud do cliente Web. Confira o pacote `br.com.timachado.vasos` e o SHA-1 do certificado do APK efetivamente instalado. O APK 1.3.0 em teste tem SHA-1 `BB:23:65:F0:E8:A9:DA:C5:49:41:05:38:C4:6E:7C:1F:38:21:4D:A5`; o certificado permanente de 1.2.0 é diferente (`05:5B:D8:C6:B2:B7:B3:F1:B8:31:8F:A7:6A:4A:AD:17:3C:1E:43:04`). Não crie uma terceira chave. Verifique a assinatura da próxima versão antes de registrar o cliente Android. O botão usa o ID Web para solicitar o token e mantém a verificação de nonce. O servidor atribui automaticamente o perfil integrante a novos usuários Google confirmados. A conta do responsável é designada líder por operação administrativa, nunca por ordem de cadastro ou escolha do cliente. Não há convite obrigatório.

## Compilação e distribuição

O fluxo Android APK executa os testes unitários e gera o APK de depuração e o APK de produção sem assinatura. Verifica as duas artes originais e que o pacote de produção não permite depuração. Os artefatos ficam disponíveis na execução.

O APK de depuração é destinado a testes. A chave permanente de produção fica em armazenamento privado, fora do repositório. A equipe pode assinar o APK de produção sem assinatura usando scripts/sign-release.sh e as ferramentas Android SDK Build Tools; sempre reutilize a mesma chave e aumente versionCode nas novas versões. Faça testes de instalação, atualização, leitura offline, sincronização e uso no palco em dispositivos reais. A distribuição direta pode ser feita por um link privado ou pelo WhatsApp. Para publicação na Play Store, prepare um Android App Bundle assinado, a ficha do aplicativo e a declaração de privacidade.

## Acessos e administração

O acesso Google é direto. O líder pode remover integrantes; a revogação permanece ativa mesmo após novo login. Convites opcionais para acesso legado são gerados no servidor, guardados como hash e utilizados uma única vez. As permissões sobre o catálogo são verificadas pelo banco, inclusive para clientes que não usam o aplicativo. Ao sair ou quando a remoção é confirmada online, o aplicativo descarta sua cópia local do catálogo do grupo.

As contas ativadas por convite têm um nome de usuário interno e senha. Não usam envio automático de e-mail. Guarde sua senha. Em caso de perda, o líder pode remover o acesso antigo do integrante e emitir outro convite; a recuperação do líder deve ser feita pelo administrador do projeto após confirmar a identidade.

A função de ativação legada usa a credencial administrativa somente no servidor. O cadastro direto Google usa um gatilho de banco restrito e verificado, documentado em supabase/google_direct_access.sql. A chave pública do aplicativo não permite promover usuários a líder. O repositório não contém códigos de convite válidos nem credenciais administrativas.


