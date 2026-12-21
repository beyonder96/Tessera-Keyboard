# Tessera Keyboard ⌨️

![Android](https://img.shields.io/badge/Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-0095D5?&style=for-the-badge&logo=kotlin&logoColor=white)

**Tessera Keyboard** é um teclado customizado para Android desenvolvido em Kotlin. Ele foca em uma interface minimalista e fluida, oferecendo usabilidade avançada, performance otimizada e um conjunto de recursos modernos para melhorar a sua experiência de digitação.

---

## ✨ Funcionalidades Principais (v1.4.4)

* 🎯 **Swipe Híbrido (SHARK² + Beam Search sobre Trie + 120Hz):** Decodificador espacial reformulado com `MotionEvent` histórico (120Hz), buffer pré-glide, proteção contra flick rápido de acentos, âncoras ordenadas para letras dobradas/repetidas e substituição em 1 toque pós-swipe nas pílulas ou Backspace da palavra inteira.
* ⚡ **Predição Inteligente Best-First & Trigramas:** `TrieDictionary` guiada por `maxSubtreeFreq` sem corte alfabético, quebra automática de palavras coladas (`bomdia` $\rightarrow$ `bom dia`) e reordenação contextual por trigramas e bigramas.
* 👻 **Ghost Typing Inline Opcional:** Sugestões fantasma em cinza translúcido após o cursor com aceitação por deslize rápido para a direita na barra de espaço e limpeza atômica em edição normal ou mudança de cursor (desativado em campos privados/senha).
* 🧠 **IA Evolutiva Local + Estilo Personalizado:** `UserAdaptationManager` aprende localmente vocabulário frequente, sequências contextuais, offsets de toque por tecla, supressão automática de correções rejeitadas e adapta o estilo/concisão da `ParticipativeAiEngine` com isolamento total no Modo Anônimo e campos confidenciais.
* ↩️ **Botão Enter Inteligente (Automático / Enviar / Pular Linha):** Modo **Automático** analisa o contexto do campo (`inputType` e `imeOptions`) para pular linha em notas/textos e enviar em chats/buscas (segurar faz o inverso), com opção nas configurações para forçar **Enviar** ou **Pular linha**.
* 🖼️ **"Colar Print" Confiável & Histórico Visual:** Pipeline com `FileProvider` e armazenamento local assíncrono (`ClipboardImageStore`), pill com miniatura na barra superior e cards de imagem fixáveis no histórico do clipboard — sem depender de URLs efêmeras ou bloqueios `IS_PENDING`.
* 🔐 **Preenchimento Automático Google (Inline Autofill API 30+):** Chips nativos na barra superior para senhas do Gerenciador de Senhas do Google, cartões salvos, endereços e códigos OTP via SMS, integrados ao `method.xml` e respeitando isolamento de privacidade.
* ⚡ **Motor Único 120Hz & APK Ultra-Leve (R8):** Toda a grade de teclas unificada no `TesseraKeyPlaneView` com ícones vetoriais nativos, aprendizado de vocabulário sem bloqueio de UI, `Choreographer` sob demanda e remoção de dependências ociosas + R8 (`minifyEnabled`/`shrinkResources`).
* 🌿 **Design Humano, Suave & QWERTY / ABNT2:** Paleta escura orgânica sem animações frenéticas em repouso, textos diretos em português, alternância opcional entre QWERTY limpo (padrão) e ABNT2 (`Ç` dedicado) e aplicação de temas ao vivo sem reconstruir a view do teclado.
* 💎 **Redesign Visual Inspirado no Tessera Core:** Interface do app e dashboard completamente remodelados no estilo minimalista Obsidian Void e Liquid Glass: cartões de agrupamento com cantos suaves de 26dp, cabeçalho serifado "Tessera." com indicador "MONOLITH IME", badges circulares táteis (40dp), controles segmentados para formato de tecla, cartões de temas com swatch visual dinâmico (incluindo Cyberpunk) e seletor cromático para rastro de deslize.
* 🤖 **Barra de Recomendações da IA Otimizada:** Solução definitiva para cortes de texto no copiloto de IA do teclado. O container agora conta com altura adaptativa (mínimo de 40dp), exibição expansível em até 2 linhas com elipsagem elegante, espaçamento respirável e botão de dispensa (`✕`) compacto de toque único.
* ⌨️ **Live Preview Interativo com Switcher IA:** Painel interativo de demonstração no app com suporte a todos os temas, renderização de dicas de caracteres em tempo real, animação tátil de clique e botão "Ver Barra IA ✨" para testes instantâneos.
* 🎯 **Refinamento de Dicas de Teclas & Linha Numérica:** Ocultação inteligente e dinâmica dos números secundários (`1..0`) nas teclas alfabéticas `Q..P` sempre que a Linha Numérica superior estiver habilitada, evitando redundâncias visuais e mantendo as teclas limpas.
* 🤖 **IA Participativa Resiliente (Qwen 3.8 & GPT-OSS na Groq):** Modelos de ponta da Groq (`qwen/qwen3.8-27b`, `openai/gpt-oss-20b` e `openai/gpt-oss-120b`) com descoberta dinâmica automática de modelos via API (`/models`) e cascata resiliente de fallbacks.
* 🎨 **Nova Identidade Visual & Ícones Adaptativos:** Logotipo com keycap mecânica tátil e monograma caligráfico "T" em alto contraste minimalista, suporte a ícones adaptativos do Android (API 26+) e tema dinâmico monocromático (Android 13+).
* 🔤 **Abertura Padrão Sempre em Modo Texto:** Inicialização no modo alfabético QWERTY, com reset automático de modos de símbolos e numéricos ao abrir novos campos.
* 🖼️ **Colar Fotos Direto do Clipboard (Estilo Gboard):** Suporte nativo à API de Rich Content (`commitContent`) do Android.
* ✍️ **Restauração Canônica de Acentos:** Mapeamento em memória de centenas de formas frequentes sem acento para suas formas canônicas acentuadas no português brasileiro (`voce` $\rightarrow$ `você`, `nao` $\rightarrow$ `não`, `agua` $\rightarrow$ `água`).
* ⚡ **Velocidade de Digitação & Latência Ultrabaixa:** Cache em memória de preferências de digitação, pré-aquecimento de predições para todas as 26 letras, eliminação de contenção de locks e feedback tátil/sonoro imediato.
* 🔄 **Autocorreção no Espaço com Undo no Backspace:** Espaço corrige erros automaticamente; 1 toque no Backspace desfaz imediatamente a troca e respeita a escolha original do usuário.
* 🔒 **Proteção de Privacidade Estrita:** Detecção automática de campos de senha e privados (`isPrivateOrPassword`), impedindo o vazamento ou gravação de termos confidenciais.

---

## 🚀 Como Instalar

Para usar o Tessera Keyboard no seu celular sem precisar compilar o código:

1. Baixe a versão mais recente clicando diretamente nos botões abaixo:

   [![Baixar APK Release](https://img.shields.io/badge/Baixar-APK_Release_v1.4.4-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/beyonder96/Tessera-Keyboard/raw/main/apks/app-release-v1.4.4.apk)
   [![Baixar APK Debug](https://img.shields.io/badge/Baixar-APK_Debug_v1.4.4-0095D5?style=for-the-badge&logo=android&logoColor=white)](https://github.com/beyonder96/Tessera-Keyboard/raw/main/apks/app-debug-v1.4.4.apk)
3. Instale o APK no seu dispositivo (talvez seja necessário habilitar a "Instalação de Fontes Desconhecidas" nas configurações do seu aparelho).
4. Ao final da instalação, abra o aplicativo **Tessera** ou vá até as configurações do seu Android em `Sistema > Idiomas e entrada > Teclado na tela`.
5. Ative o Tessera Keyboard e o defina como o teclado padrão.

---

## 🛠️ Para Desenvolvedores

Se você deseja contribuir para o projeto ou modificá-lo localmente, o processo é bem simples. A arquitetura central é construída usando o `InputMethodService` nativo do Android (principalmente via `StitchKeyboardService`).
Os pacotes do projeto foram organizados em boas práticas, dividindo responsabilidades em: `activity`, `service`, `api`, `manager` e `engine`.

### Pré-requisitos
- [Android Studio](https://developer.android.com/studio) atualizado
- JDK 17+
- Android SDK (API Level 33+)

### Compilando o Projeto via Terminal

```bash
# Clone o repositório
git clone https://github.com/seu-usuario/Tessera-Keyboard.git
cd Tessera-Keyboard

# Para compilar a versão de Debug (APK será gerado em app/build/outputs/apk/debug/)
./gradlew assembleDebug

# Para compilar a versão de Release
./gradlew assembleRelease
```

---

## 🤝 Contribuições

Sinta-se à vontade para realizar um *fork*, abrir *Issues* ou enviar *Pull Requests* para melhorar o projeto. Feedbacks e melhorias na engine de previsão e novas sugestões de layout são muito bem-vindas!
