---
title: "Relatar um problema do Trackhop"
description: "Como relatar um problema do Trackhop com o registro do app: o que incluir, como exportar o registro sem GitHub e o que torna um relato útil."
lang: pt-BR
i18n: reporting-a-problem
---

# Relatar um problema

1. Se puder, faça acontecer de novo, para o registro estar fresco.
2. *Configurações → Avançado → Registro → Reportar no GitHub* abre uma nova issue no GitHub com o relatório já preenchido. As issues são públicas: leia, tire o que não quiser mostrar, conte em uma ou duas frases o que você estava fazendo e envie.
3. Não tem conta no GitHub? *Exportar log*, na mesma página, salva o relatório e o registro inteiro em um arquivo de texto para anexar ou enviar. Com *Configurações → Avançado → Mostrar ferramentas de desenvolvedor* ligado, *Compartilhar detalhes técnicos* entrega o relatório como texto. Do registro do Trackhop Bridge, se você o usa, entram só as últimas 600 linhas.

O relatório traz a versão do app e do Android, os conectores conectados, as sincronizações com os serviços de origem e destino, as últimas execuções com os números e as últimas linhas do registro. O Trackhop tira o que reconhece como privado: tokens e senhas, endereços dos seus servidores, e-mails, nomes de conta e nomes em caminhos de pastas. Ele não reconhece tudo, e os nomes de playlists, músicas e artistas ficam no relatório do app: leia antes de publicar. (O relatório de um servidor Trackhop também tira esses nomes, a não ser que você peça para incluir. Mesmo assim, um nome de uma ou duas letras pode ficar: leia esse relatório também.)

O que torna um relato útil:

- o que você esperava e o que aconteceu no lugar;
- a sincronização envolvida e a hora em que rodou (o registro está em ordem de tempo);
- em uma correspondência errada: a música de origem, a que foi escolhida e, se souber, a certa.

Problemas de segurança: veja [SECURITY.md](https://github.com/xlollx/Trackhop/blob/main/SECURITY.md) (em inglês), não uma issue pública.

[Primeiros passos](primeiros-passos) · [Solução de problemas](solucao-de-problemas) · [Todas as páginas do guia](./)
