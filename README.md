# DesastreLojas V9 — beta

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

## V8 — compra e precos simplificados
- /loja comprar mercado abre a loja; clicar em produto abre selecao de quantidade. Shift+clique sugere uma pilha, sem comprar imediatamente. Escolha 1, 8, 16, 32, 64, ajuste ou maximo que cabe, confira o total e confirme.
- /loja comprar mercado ferro abre a selecao para ferro; /loja comprar mercado ferro 32 compra diretamente.
- /loja preco mercado abre editor de produtos (inclusive remotamente pelo dono). /loja preco mercado ferro abre editor individual. Botoes de + e - 0,01, 1, 10, 100 e 1000 moedas; confirmar salva. /loja preco mercado ferro 25,50 define valor exato.
- /loja configurar mercado > Editar precos. Novos produtos continuam por /loja estoque mercado 10 ou /loja depositar mercado 10.
- TAB sugere nomes de produtos, com aliases em portugues para materiais comuns e identificadores originais para outros. Nomes duplicados ou itens personalizados ambiguos usam numero ou selecao visual. IDs anteriores continuam aceitos.
- O editor nao altera quantidade nem registra venda; a compra GUI revalida identidade, preco, desconto, saldo, estoque, inventario, claim e proximidade. Cancelar nao cobra.
- Testar paginacao, cliques rapidos, shift, drag, cancelamento, mudanca simultanea de preco/desconto/estoque, compra com saldo ou espaco insuficiente, propriedade, precos decimais e persistencia apos reinicio. Nao ha validacao em runtime ainda.

## V9 — editor da loja oficial
/lojaadm abre um inventario de administracao do EconomyShopGUI. Selecione categoria e produto, ajuste buy/sell, confirme ou cancele. A adicao de itens da mao usa /lojaadm adicionar categoria compra venda. A exclusao exige confirmacao. O comando trocar aceita apenas produtos simples sem metadados especiais. Nao modifica diretamente os YAMLs: le o catalogo atual e usa editshop e sreload como o proprio administrador, nunca console. Requer desastrelojas.lojaoficial.admin, EconomyShopGUI.reload e as permissoes EconomyShopGUI.eshop.edititem/addhanditem/deleteitem pertinentes. Nao conceda a default. Produtos com precos multiplos ou atalhos de subcategoria ficam fora do editor; categorias ambiguas sao omitidas. Precos sao os de referencia do arquivo, nao os valores efetivos com desconto. Teste comandos nativos, categorias aninhadas, permissao sem OP, alteracao, cancelamento e recarga em uma copia. A resposta de sucesso do comando nativo deve ser conferida; dispatch nao confirma persistencia. A traducao PT-BR continua em pacote separado.
