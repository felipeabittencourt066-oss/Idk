# Nexus Connect 0.2 alpha

Atualização: paleta ouro do QML, painel de pareamento recolhível, erros separados por campo e armazenamento protegido, diagnóstico HTTP/TLS/rede. Sem alteração no protocolo WSS ou na validação do certificado. Porta 18766 fixa. O servidor original oferece chamadas; chat depende do complemento opcional já incluído, não instalado automaticamente.

Build: GitHub Actions → Build Nexus Connect APK → Run workflow → artifact Nexus-Connect-v0.2-debug. Se a assinatura debug for diferente, desinstale a versão anterior e refaça o pareamento. Não compartilhe token. APK não compilado neste ambiente.

# Nexus Connect 0.1-alpha

Cliente Android nativo (Java), ARM64, Android 8 ou posterior. Projeto-fonte experimental, **não compilado nem testado em Android neste ambiente**. Não inclui SDK, Gradle, APK, LLM, tokens, chaves ou dados pessoais. O celular utiliza o LFM/STT/TTS do computador pela chamada; não há inferência local nesta versão.

## O que foi escrito

- Pareamento manual pelo IPv4, token e SHA-256 do certificado DER autoassinado do Nexus. Token e dados de pareamento cifrados por chave AES-GCM do Android Keystore. A confiança TLS fica restrita à conexão deste app, ao IP informado e ao certificado pinado; sem fallback HTTP.
- WSS `/v1/connect` porta 18766, `Authorization: Bearer`, sem Origin, heartbeat JSON de 25 s. Reconexão com espera progressiva; sem retomar chamadas.
- Chamada nos dois sentidos: aceitar/recusar, confirmação obrigatória no PC para chamadas iniciadas pelo celular, desligar, silenciar. Oferta WebRTC enviada após ICE completo, sem STUN/TURN, uma faixa de áudio, DTLS-SRTP, sem vídeo/data channel. AEC/NS/AGC solicitados; eficácia depende do dispositivo.
- Serviço de conexão em primeiro plano iniciado manualmente, notificação persistente, notificação de chamada CallStyle (Android 12+) e tela bloqueada quando o Android permite. Microfone somente após autorização/ação de atender ou ligar e negociação aceita. Não é discador de operadora nem integração Telecom/Core-Telecom.
- Chat opcional, habilitado somente se o servidor anunciar `chat` em `hello`. Histórico curto em RAM, uma solicitação de cada vez, sem ações remotas. O servidor original só tem áudio.

## Compilar sem instalar nada pesado no PC (opcional)

O workflow `.github/workflows/apk.yml` permite gerar um APK de teste no GitHub Actions. Isso usa infraestrutura externa **só para compilar**, não para operar o aplicativo. Requer conta/repositório com Actions disponíveis, sujeito à cota do serviço; não é garantia de gratuidade ilimitada. Use com autorização do responsável quando necessário.

1. Extraia o ZIP. Crie um repositório privado vazio no GitHub e envie o conteúdo desta pasta (incluindo `.github`), sem enviar token, certificado privado, configurações ou o seu projeto Nexus inteiro. Se preferir não enviar o backend opcional, exclua a pasta `desktop` do repositório.
2. Em Actions, escolha `Build Nexus Connect APK` → `Run workflow`. Se não aparecer, confira se o arquivo de workflow foi enviado à branch padrão e Actions está habilitado.
3. Se o build passar, baixe o artefato `Nexus-Connect-debug`. Dentro dele estará `app-debug.apk`. Se falhar, não há APK funcional; confira o log. O APK é de teste, assinado com chave de debug, não de produção. Só instale builds que você próprio gerou e verificou. Não desative a proteção geral do telefone.

## Compilar localmente (se preferir)

JDK 17 + Gradle 8.9 + Android SDK platform 35/build-tools 34.0.0. Não precisa de emulador, NDK, WSL ou Android Studio se já tiver essas ferramentas de linha de comando. Configure `JAVA_HOME`, `ANDROID_HOME` e o PATH do Gradle. Aceite as licenças do SDK após lê-las. Rode `BUILD.bat` ou `gradle :app:assembleDebug`. O primeiro build baixa bibliotecas e pode consumir alguns GB; o ZIP é pequeno justamente porque não as inclui. APK em `app/build/outputs/apk/debug/app-debug.apk`. O APK ARM64 é voltado ao seu Poco X5 5G; não cobre dispositivos 32 bits/x86.

## Usar com o seu Nexus

1. PC e celular na mesma rede Wi-Fi/LAN. Não abra a porta 18766 na internet nem configure encaminhamento no roteador. No Windows, permita somente na rede privada confiável, se necessário.
2. No Nexus Desktop, Ajustes → Nexus Connect → Ativar Connect → Dados de pareamento. No PC, `ipconfig` mostra o IPv4 do adaptador ativo. Use o token e o SHA-256 exibidos pelo próprio Nexus, não compartilhe esses dados.
3. No app, preencha IPv4 (sem `wss://` ou porta), token e pin. Salve e conecte. Autorize notificações. Verifique se aparece `Conectado ao Nexus`.
4. Para receber: deixe o serviço ativo e use `Chamar celular` no desktop. O telefone deve mostrar notificação e, se permitido, a tela da chamada. Atenda e conceda microfone. Para ligar para o PC: toque `Ligar para o Nexus`, confirme no próprio desktop e aguarde áudio.
5. Para testar segundo plano, volte à tela inicial ou bloqueie o telefone; não force a parada do app. Habilite notificações de chamada/tela cheia pelas configurações do Android (Android 14+ pode exigir autorização específica). Em alguns aparelhos, economia de bateria/MIUI/HyperOS e suspensão do Wi-Fi interrompem a conexão. Ajuste apenas o aplicativo se desejar, sem desativar proteções globais.
6. Desconectar para parar o serviço; Esquecer pareamento apaga o token local. Revogar também no desktop invalida o token. Certificado renovado exige novo pin.

## Mensagens (complemento opcional)

`desktop/connect.py` é uma cópia do `connect.py` fornecido pelo usuário, acrescida do chat. Não substitua arquivos se já atualizou o backend; nesse caso, compare e aplique só a extensão. Para a versão original enviada nesta conversa: encerre o Nexus, faça backup de `voiceaudio/connect.py`, substitua somente esse arquivo pelo da pasta `desktop` e reinicie. Não substitua `main.py`. O patch usa o `model.complete` local já usado pelo seu main.py e não usa o dispatcher de comandos. Se houver erro, restaure o backup. Teste chamadas e texto de novo. O chat não envia notificações espontâneas do PC nem sincroniza histórico; é pergunta-resposta.

Extensão JSON v1 (negociada em `hello.capabilities`):

- app → PC: `{"v":1,"type":"chat","message_id":"UUID","text":"Olá"}`
- PC → app: `{"v":1,"type":"chat_reply","message_id":"UUID","text":"Resposta"}`
- PC → app: `{"v":1,"type":"chat_error","message_id":"UUID","code":"busy"}` (também `invalid_text`, `model_unavailable`).

Texto até 1000 caracteres, resposta até 4000. Uma tarefa de chat por vez; chamadas e chat não simultâneos nesta versão. O histórico (até seis mensagens) é descartado na desconexão. Uma inferência síncrona já iniciada pode continuar no desktop até seu timeout mesmo se a conexão cair. As respostas do modelo local não são garantidamente corretas; nenhuma resposta dispara ações.

## Limites / testes necessários

- Não existe serviço push ou servidor cloud no runtime. A ligação só chega enquanto o processo/serviço e a rede estiverem vivos. Se o app for forçado a parar, Android matar o processo, PC desligar ou a rede cair, não há chamada. Sem dados móveis ou NAT traversal no protocolo atual. Tela cheia não garantida; depende do sistema. Toque/vibração dependem do canal, modo silencioso e permissões. Não é uma implementação de chamada de emergência.
- O servidor original mantém somente um cliente e expira a chamada após 45 s. O app não permite aceitar pelo celular uma chamada que ele mesmo iniciou.
- Não foi gerado APK aqui: SDK/Gradle ausentes e download de dependências indisponível no ambiente. O código Java, WebRTC e Android não passaram por compilação/teste de dispositivo. Não use como distribuição comercial antes de revisar e testar.
- Testes no aparelho: pin errado/token errado devem impedir conexão; pareamento correto; chamadas PC→celular e celular→PC; recusar; testar microfone só após consentimento; desligar; perda de Wi-Fi; bloquear a tela; expirar 45s; repetir chamadas; testar chat original desabilitado e patch habilitado. Confira eco/latência e consumo de bateria. Revise a versão das dependências antes de publicação.

## Verificações realizadas nesta entrega

- As quatro classes Java passaram pela análise sintática do compilador Javac (sem resolver bibliotecas Android/WebRTC). O manifesto e o ícone foram verificados como XML bem-formado.
- `desktop/connect.py` passou pela compilação sintática Python e por teste de integração WSS local com cofre e modelo simulados: pin correto do cliente de teste, rejeição de token incorreto, hello, ping/pong, resposta de texto, sinalização de chamada nos dois sentidos, recusa e exigência de autorização no PC. O teste não negociou áudio WebRTC nem utilizou o LFM real.

## 0.3 Alpha — modo independente

- O assistente local é um interpretador determinístico de intenções, não um LLM. Responde hora, data, estado e saudações. Perguntas abertas usam o desktop quando a capacidade `chat` estiver disponível; o complemento desktop opcional já presente continua necessário para chat v1. Nenhum modelo de IA foi incluído nesta versão.
- Em Automação local, configure o MAC da placa de rede do PC e o broadcast IPv4 da rede (não presuma /24; confira a máscara da rede). O PC precisa ter Wake-on-LAN habilitado e suportar o estado de energia atual. O celular precisa estar na mesma LAN capaz de entregar broadcasts. Não encaminhe portas no roteador.
- Exemplo: “Nexus, liga meu PC amanhã ao meio-dia”. Confira data, hora e confirme. “Liga meu PC agora” abre confirmação de envio imediato. Há uma tarefa persistente por vez, cancelável. A aplicação não executa comandos de terminal.
- AlarmManager solicita horário exato com a permissão correspondente; sem ela, o Android pode atrasar. Não há garantia de execução se o celular estiver desligado, sem rede, com app forçadamente interrompido ou sujeito a restrições do fabricante. Após reinício, tarefas futuras são reagendadas; horários perdidos não são executados automaticamente. O envio UDP não prova que o PC ligou. O serviço de conexão existente tenta reconectar enquanto está ativo.
- Pareamento e pin TLS permanecem intactos. Não envie tokens a terceiros. O MAC e broadcast locais ficam nas preferências privadas do app. Nenhuma credencial real acompanha este ZIP.
- Teste local do parser (JDK 17): `javac -d out app/src/main/java/com/nexus/connect/LocalAssistant.java tests/LocalAssistantTest.java` e `java -ea -cp out com.nexus.connect.LocalAssistantTest`. O APK deve ser compilado pelo workflow GitHub Actions; esta versão ainda não foi testada em Android real.
- APK debug gerado em outra execução do GitHub pode usar outra chave de assinatura. Se o Android recusar atualização, será necessário usar a mesma chave ou desinstalar a versão antiga (isso remove pareamento e tarefas locais).
