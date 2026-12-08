# DesastreLojas V7 — beta

Plugin de lojas pessoais para o DesastreCraft. O código é experimental, não validado em execução. Mantenha ativado: false até concluir os testes em uma cópia do servidor.

## Compilação
Java 25 e Maven: mvn -B clean package. No GitHub, abra Actions > Compilar DesastreLojas; ao terminar com sucesso, baixe o artifact DesastreLojas. O JAR fica em target/DesastreLojas.jar.

## Dependências
Paper, Vault com EssentialsX, LandClaimPlugin e WorldGuard/WorldEdit. LuckPerms para permissões. Verifique as versões reais do servidor.

## Regras
NPC custa 1000 moedas, máximo 5 por jogador. Estoque real virtual, taxa de venda de 1%, descontos definidos pelo proprietário (0 a 45%) até meia-noite de Brasília. NPCs em regiões WorldGuard apenas para ADM. Não há geração de itens.

## Comandos
/loja ajuda, criar, lista, ver, estoque, depositar, retirar, comprar, preco, desconto, nome, aparencia, remover, financas, historico, funil e desvincular. Use /loja ajuda para a sintaxe.

## Instalação e testes
Faça backup completo de mundos, dados, JARs e economia. Instale apenas no servidor de testes primeiro. Ative ativado: true no config.yml e reinicie. Não use /reload. Conceda desastrelojas.usar a uma conta de teste sem OP; desastrelojas.admin somente a administradores. Teste criação, estoque, preços, vendas offline, claims, barris, impostos, menus e reinícios. Confira que o lobby e suas proteções continuam intactos. Se houver transacao-pendente.txt, suspenda as lojas e reconcilie os dados; não apague o marcador sem investigar. O estoque e a economia não são uma transação atômica; falhas podem gerar inconsistências. Não instale em produção antes de validar.

Este repositório não contém mundos, saldos, senhas ou dados de jogadores.

## Novidades V6
- /loja criar Mercado Celeste
- /loja configurar mercado_celeste (ou /loja gerenciar mercado_celeste)
- Shift + clique direito no NPC proprio abre o gerenciamento; visitantes abrem a loja normal.
- /loja estoque mercado_celeste 10
- /loja desconto mercado_celeste 20
- /loja financas mercado_celeste
- /loja aparencia mercado_celeste fazendeiro
- TAB sugere comandos e nomes; nomes sao insensiveis a maiusculas e acentos. Use _ no lugar dos espacos. Nomes repetidos de um mesmo dono sao recusados para novas lojas e renomeacoes; se dois donos usarem o mesmo nome, compradores podem informar Dono:nome_da_loja. Lojas legadas ambiguas aceitam o ID antigo. Os IDs internos, UUIDs, estoque e historico nao sao alterados.
- Config.yml em portugues; na primeira inicializacao as chaves antigas sao migradas com copia de seguranca. Se coexistirem chaves antigas e novas, prevalecem as novas. Preserve config.yml, shops.yml e os marcadores de transacoes ao substituir o JAR.
- Menu de gerenciamento com atalhos, instrucoes e descontos predefinidos; precos livres e quantidades ainda sao definidos por comandos. 
- Validar em uma copia: configuracao antiga com valores personalizados, lojas preexistentes e nomes duplicados, renomeacao, TAB, dois donos com mesmo nome, controle de proprietario, menus e transacoes. Nao remover a protecao do claim ou do lobby.

## V7 — gerenciamento remoto
- /loja configurar <nome>, financas, historico, preco, desconto, nome, aparencia, desvincular e remover funcionam a distancia, inclusive entre mundos carregados, somente para o proprietario. Lista continua global.
- Comprar, ver produtos, depositar, retirar, estoque e vincular funil continuam exigindo proximidade. Validade do claim continua obrigatoria para operacoes comerciais e alteracoes de preco, desconto, nome e aparencia.
- Remover exige estoque vazio e NPC confirmado pelo UUID e etiqueta da loja. Nao ha reembolso; o registro financeiro da loja e removido. Se a chunk existente estiver descarregada, o plugin a carrega temporariamente; nao gera terreno nem mantem ticket permanente. Se o NPC nao for localizado, preserva os dados e pede atendimento administrativo. Intervalo de tres segundos entre buscas de NPCs descarregados por sessao.
- O menu de gerenciamento pode abrir remotamente, mas a opcao de ver produtos ainda exige proximidade. O acesso a finanças e historico funciona mesmo se a loja estiver suspensa.
- Antes de instalar: backup de mundos, dados da economia, shops.yml e config.yml. Testar com jogador sem OP em outro mundo, chunk descarregada, loja cheia, loja vazia, tentativa por nao proprietario, nome e aparencia apos reiniciar, compra/retirada/deposito distantes bloqueados e claim perdido. Nao apagar dados manualmente.
