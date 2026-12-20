# Jarvis (Android)

Assistente de voz que controla o celular: você diz "Jarvis, abra o WhatsApp e ..." e o Claude lê a tela, decide e executa toques, digitação e rolagem.

## Como instalar
1. Instale o Android Studio e abra a pasta `jarvis` (ele sincroniza o Gradle sozinho).
2. Conecte o celular (depuração USB ligada) e clique em Run.
3. No app: cole sua chave da API (console.anthropic.com), toque em "Permitir ..." e "Ativar acessibilidade do Jarvis".
   - Em Android 13+, se a opção de acessibilidade estiver bloqueada: Configurações > Apps > Jarvis > menu ⋮ > "Permitir configurações restritas".
4. Toque em "Iniciar escuta" e diga: "Jarvis, abra o Chrome e pesquise receita de bolo".

## Estrutura
- `VoiceService`: escuta contínua (palavra "Jarvis") e fala as respostas.
- `Agent`: laço do agente com a API de mensagens do Claude.
- `Tools`: ferramentas (abrir app, tocar, digitar, rolar, ligar...).
- `JarvisAccessibilityService`: lê a tela e executa gestos.

## Limites
- Cada pedido usa a API (custa tokens).
- Reconhecimento de voz do Android reinicia a cada frase (pode haver um "bip" em alguns aparelhos).
- Apps com tela protegida (banco, senhas) bloqueiam a leitura.
- O Jarvis pede confirmação antes de compras, pagamentos e mensagens.
