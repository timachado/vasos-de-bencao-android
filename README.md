# Pasta de Louvor – Vasos de Bênção

Aplicativo nativo Android para consulta de músicas e organização de cultos. Interface em português do Brasil, com tema claro e escuro. Android 8 ou superior.

## Uso pelo grupo

- O líder entra com a conta autorizada, atualiza o catálogo e cadastra as músicas com título, tom, letra, cifras entre colchetes, intérprete e anotações.
- Para preparar um culto, abra Repertórios, escolha a data no calendário e inclua as músicas na ordem desejada. Defina o tom de cada música. Compartilhe o repertório pelo menu de compartilhamento do Android, escolhendo WhatsApp.
- Os integrantes autorizados entram com suas contas para sincronizar o mesmo catálogo. As favoritas são pessoais e ficam no aparelho.
- Após sincronizar, o catálogo salvo pode ser lido offline. Para publicar alterações é preciso estar conectado com uma conta de líder. Se a publicação falhar, o formulário permanece aberto para uma nova tentativa.
- Em um repertório, toque em Iniciar culto para entrar no modo palco. Use os botões fixos para ajustar o tom, o tamanho do texto e a rolagem. Toque em Próxima para continuar com a próxima música na ordem do culto.

Cadastre apenas conteúdo que o grupo tem autorização para utilizar. O aplicativo começa com dois exemplos fictícios.

## Compilação e distribuição

O fluxo Android APK no GitHub Actions executa testes unitários, compila o APK de depuração e verifica se as artes originais estão presentes no pacote. O artefato fica disponível na página da execução.

O APK de depuração é destinado a testes. Para distribuir ao grupo, gere um APK de produção assinado com uma chave permanente e faça testes de instalação, atualização, leitura offline, sincronização e uso no palco em dispositivos reais. A distribuição direta pode ser feita por um link privado ou pelo WhatsApp. Para publicação na Play Store, prepare um Android App Bundle assinado, a ficha do aplicativo e a declaração de privacidade.

A concessão de acesso ao catálogo depende das contas e permissões configuradas no serviço de autenticação do grupo.

