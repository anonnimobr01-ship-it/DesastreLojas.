# DesastreLojas V5 — beta

Plugin de lojas pessoais para o DesastreCraft. O código é experimental, não validado em execução. Mantenha enabled: false até concluir os testes em uma cópia do servidor.

## Compilação
Java 25 e Maven: mvn -B clean package. No GitHub, abra Actions > Compilar DesastreLojas; ao terminar com sucesso, baixe o artifact DesastreLojas. O JAR fica em target/DesastreLojas.jar.

## Dependências
Paper, Vault com EssentialsX, LandClaimPlugin e WorldGuard/WorldEdit. LuckPerms para permissões. Verifique as versões reais do servidor.

## Regras
NPC custa 1000 moedas, máximo 5 por jogador. Estoque real virtual, taxa de venda de 1%, descontos definidos pelo proprietário (0 a 45%) até meia-noite de Brasília. NPCs em regiões WorldGuard apenas para ADM. Não há geração de itens.

## Comandos
/loja ajuda, criar, lista, ver, estoque, depositar, retirar, comprar, preco, desconto, nome, aparencia, remover, financas, historico, funil e desvincular. Use /loja ajuda para a sintaxe.

## Instalação e testes
Faça backup completo de mundos, dados, JARs e economia. Instale apenas no servidor de testes primeiro. Ative enabled: true no config.yml e reinicie. Não use /reload. Conceda desastrelojas.usar a uma conta de teste sem OP; desastrelojas.admin somente a administradores. Teste criação, estoque, preços, vendas offline, claims, barris, impostos, menus e reinícios. Confira que o lobby e suas proteções continuam intactos. Se houver transacao-pendente.txt, suspenda as lojas e reconcilie os dados; não apague o marcador sem investigar. O estoque e a economia não são uma transação atômica; falhas podem gerar inconsistências. Não instale em produção antes de validar.

Este repositório não contém mundos, saldos, senhas ou dados de jogadores.
