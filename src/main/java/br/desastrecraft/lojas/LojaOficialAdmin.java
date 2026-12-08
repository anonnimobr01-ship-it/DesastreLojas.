package br.desastrecraft.lojas;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import java.nio.file.*;
import java.math.BigDecimal;
import java.util.*;

public final class LojaOficialAdmin implements Listener,TabExecutor {
    private final JavaPlugin plugin;
    private static final String PERM="desastrelojas.lojaoficial.admin";
    private static final String BASE="EconomyShopGUI.eshop.";
    private record Categoria(String id,String titulo,Path arquivo,Material icone){}
    private record Produto(Categoria categoria,String index,String material,String nome,String compra,String venda,String tamanho,String assinatura){}
    private static final class Tela implements InventoryHolder {
        Inventory inv; final String tipo,secao; final int pagina;
        final Map<Integer,Categoria> categorias=new HashMap<>();
        final Map<Integer,Produto> produtos=new HashMap<>();
        Produto produto; String campo; long valor;
        Tela(String tipo,String secao,int pagina){this.tipo=tipo;this.secao=secao;this.pagina=pagina;}
        @Override public Inventory getInventory(){return inv;}
    }
    public LojaOficialAdmin(JavaPlugin plugin){this.plugin=plugin;}
    private void msg(Player p,String texto){p.sendMessage("§6[Loja oficial] §f"+texto);}
    private void exigir(boolean ok,String texto){if(!ok)throw new IllegalArgumentException(texto);}
    private Plugin economia(){
        Plugin e=Bukkit.getPluginManager().getPlugin("EconomyShopGUI");
        exigir(e!=null&&e.isEnabled(),"EconomyShopGUI indisponivel.");
        return e;
    }
    private boolean permitido(Player p){return p.hasPermission(PERM);}
    private boolean atual(Player p,Tela t){return p.isOnline()&&permitido(p)&&p.getOpenInventory().getTopInventory().getHolder()==t;}
    private boolean token(String x){return x!=null&&x.matches("[A-Za-z0-9_-]+");}
    private YamlConfiguration ler(Path path)throws Exception{
        YamlConfiguration y=new YamlConfiguration();y.load(path.toFile());return y;
    }
    private List<Categoria> categorias()throws Exception{
        Path raiz=economia().getDataFolder().toPath();
        Path shops=raiz.resolve("shops"),sections=raiz.resolve("sections");
        exigir(Files.isDirectory(shops),"Pasta shops nao encontrada.");
        List<Categoria> lista=new ArrayList<>();
        try(var stream=Files.walk(shops)){
            for(Path path:stream.filter(Files::isRegularFile).filter(x->x.toString().endsWith(".yml")).sorted().toList()){
                String arquivo=path.getFileName().toString(),id=arquivo.substring(0,arquivo.length()-4);
                if(!token(id))continue;
                Path sec=sections.resolve(shops.relativize(path));
                if(!Files.isRegularFile(sec))continue;
                YamlConfiguration y=ler(sec);
                if(!y.getBoolean("enable",true)||y.getBoolean("display-item",false))continue;
                Material m=Material.matchMaterial(y.getString("item.material","CHEST"));
                String titulo=y.getString("item.displayname",id);
                if(titulo==null||titulo.isBlank())titulo=id;
                lista.add(new Categoria(id,ChatColor.translateAlternateColorCodes('&',titulo),path,m==null||!m.isItem()||m.isAir()?Material.CHEST:m));
            }
        }
        // Um nome de secao ambiguo nunca e enviado a um comando nativo.
        Map<String,Long> contagem=new HashMap<>();
        for(Categoria c:lista)contagem.merge(c.id.toLowerCase(Locale.ROOT),1L,Long::sum);
        return lista.stream().filter(c->contagem.get(c.id.toLowerCase(Locale.ROOT))==1).toList();
    }
    private Categoria categoria(String id)throws Exception{
        return categorias().stream().filter(c->c.id.equalsIgnoreCase(id)).findFirst()
            .orElseThrow(()->new IllegalArgumentException("Categoria nao encontrada ou ambigua. Use /lojaadm e TAB."));
    }
    private List<Produto> produtos(Categoria c)throws Exception{
        ConfigurationSection pages=ler(c.arquivo).getConfigurationSection("pages");
        List<Produto> lista=new ArrayList<>();
        if(pages==null)return lista;
        for(String page:pages.getKeys(false)){
            if(!token(page))continue;
            ConfigurationSection items=pages.getConfigurationSection(page+".items");
            if(items==null)continue;
            for(String key:items.getKeys(false)){
                if(!token(key))continue;
                ConfigurationSection i=items.getConfigurationSection(key);
                if(i==null||i.contains("section")||!i.contains("material")||(!i.contains("buy")&&!i.contains("sell")))continue;
                if(i.contains("buy-prices")||i.contains("sell-prices"))continue;
                String material=i.getString("material",""),nome=i.getString("displayname",material);
                if(nome==null||nome.isBlank())nome=material;
                lista.add(new Produto(c,page+".items."+key,material,ChatColor.translateAlternateColorCodes('&',nome),
                    i.getString("buy","-1"),i.getString("sell","-1"),i.getString("stack-size","1"),i.getValues(true).toString()));
            }
        }
        return lista;
    }
    private Produto conferir(Produto antigo)throws Exception{
        Categoria c=categoria(antigo.categoria.id);
        exigir(c.arquivo.equals(antigo.categoria.arquivo),"Categoria mudou. Abra novamente.");
        Produto novo=produtos(c).stream().filter(x->x.index.equals(antigo.index)).findFirst()
            .orElseThrow(()->new IllegalArgumentException("Produto nao encontrado. Abra novamente."));
        exigir(novo.assinatura.equals(antigo.assinatura),"Produto mudou. Abra novamente para evitar sobrescrever outra edicao.");
        return novo;
    }
    private ItemStack botao(Material m,String nome,String... lore){
        ItemStack item=new ItemStack(m);ItemMeta meta=item.getItemMeta();
        if(meta!=null){meta.setDisplayName(nome);meta.setLore(Arrays.asList(lore));item.setItemMeta(meta);}return item;
    }
    private Material material(String nome){Material m=Material.matchMaterial(nome);return m==null||!m.isItem()||m.isAir()?Material.PAPER:m;}
    private void paginar(Tela t,int tamanho){
        if(t.pagina>0)t.inv.setItem(45,botao(Material.ARROW,"Pagina anterior"));
        if((t.pagina+1)*45<tamanho)t.inv.setItem(53,botao(Material.ARROW,"Proxima pagina"));
    }
    private void menu(Player p,int pagina)throws Exception{
        List<Categoria> cs=categorias();pagina=Math.max(0,Math.min(pagina,Math.max(0,(cs.size()-1)/45)));
        Tela t=new Tela("categorias","",pagina);t.inv=Bukkit.createInventory(t,54,"Loja oficial - administracao");
        for(int k=pagina*45;k<cs.size()&&k<(pagina+1)*45;k++){
            Categoria c=cs.get(k);int slot=k%45;t.categorias.put(slot,c);
            t.inv.setItem(slot,botao(c.icone,c.titulo,"§7"+c.id,"§aClique para editar produtos"));
        }
        paginar(t,cs.size());t.inv.setItem(49,botao(Material.BOOK,"§eAdicionar item da mao","/lojaadm adicionar categoria compra venda","-1 desativa uma operacao"));p.openInventory(t.inv);
    }
    private void lista(Player p,Categoria c,int pagina)throws Exception{
        List<Produto> ps=produtos(c);pagina=Math.max(0,Math.min(pagina,Math.max(0,(ps.size()-1)/45)));
        Tela t=new Tela("produtos",c.id,pagina);t.inv=Bukkit.createInventory(t,54,"Produtos: "+c.id);
        for(int k=pagina*45;k<ps.size()&&k<(pagina+1)*45;k++){
            Produto q=ps.get(k);int slot=k%45;t.produtos.put(slot,q);
            t.inv.setItem(slot,botao(material(q.material),q.nome,"§aCompra: "+q.compra,"§eVenda: "+q.venda,
                "§7Quantidade de referencia: "+q.tamanho,"§7"+q.index,"§aClique para editar"));
        }
        paginar(t,ps.size());t.inv.setItem(48,botao(Material.ARROW,"Voltar as categorias"));
        t.inv.setItem(49,botao(Material.CHEST,"Adicionar item da mao","/lojaadm adicionar "+c.id+" compra venda"));p.openInventory(t.inv);
    }
    private void detalhe(Player p,Produto q,int pagina){
        Tela t=new Tela("detalhe",q.categoria.id,pagina);t.produto=q;t.inv=Bukkit.createInventory(t,27,"Editar produto oficial");
        t.inv.setItem(4,botao(material(q.material),q.nome,"§7"+q.material,"Quantidade de referencia: "+q.tamanho));
        t.inv.setItem(10,botao(Material.GOLD_INGOT,"§aPreco de compra: "+q.compra,"Clique para alterar"));
        t.inv.setItem(12,botao(Material.EMERALD,"§ePreco de venda: "+q.venda,"Clique para alterar"));
        t.inv.setItem(14,botao(Material.NAME_TAG,"Trocar material","/lojaadm trocar "+q.categoria.id+" "+q.index+" MATERIAL"));
        t.inv.setItem(16,botao(Material.BARRIER,"§cExcluir produto","Abre uma confirmacao"));
        t.inv.setItem(22,botao(Material.ARROW,"Voltar"));p.openInventory(t.inv);
    }
    private long cents(String v){
        try{
            BigDecimal b=new BigDecimal(v.replace(',','.'));
            exigir(b.compareTo(BigDecimal.valueOf(-1))==0||b.signum()>=0,"Use -1 (desativado) ou um valor nao negativo.");
            exigir(b.compareTo(BigDecimal.valueOf(100000000))<=0,"Preco acima do limite de 100 milhoes.");
            return b.movePointRight(2).longValueExact();
        }catch(NumberFormatException|ArithmeticException e){throw new IllegalArgumentException("Preco invalido. Use ate duas casas decimais.");}
    }
    private String dinheiro(long v){return BigDecimal.valueOf(v,2).stripTrailingZeros().toPlainString();}
    private void ajuste(Player p,Produto q,int pagina,String campo,long valor){
        Tela t=new Tela("ajuste",q.categoria.id,pagina);t.produto=q;t.campo=campo;t.valor=valor;t.inv=Bukkit.createInventory(t,54,"Ajustar "+(campo.equals("buy")?"compra":"venda"));
        t.inv.setItem(4,botao(material(q.material),q.nome,"§eNovo valor: "+(valor==-100?"desativado":dinheiro(valor)),"Quantidade de referencia: "+q.tamanho));
        long[] passos={1,100,1000,10000,100000};
        for(int i=0;i<5;i++){
            t.inv.setItem(11+i,botao(Material.RED_STAINED_GLASS_PANE,"-"+dinheiro(passos[i])));
            t.inv.setItem(20+i,botao(Material.LIME_STAINED_GLASS_PANE,"+"+dinheiro(passos[i])));
        }
        t.inv.setItem(30,botao(Material.BARRIER,"Desativar esta operacao (-1)"));
        t.inv.setItem(31,botao(Material.PAPER,"Digitar valor exato","Clique para ver o comando"));
        t.inv.setItem(45,botao(Material.ARROW,"Voltar sem salvar"));
        t.inv.setItem(49,botao(Material.EMERALD,"§aSalvar e recarregar"));
        t.inv.setItem(53,botao(Material.BARRIER,"Cancelar"));p.openInventory(t.inv);
    }
    private void confirmarExclusao(Player p,Produto q,int pagina){
        Tela t=new Tela("excluir",q.categoria.id,pagina);t.produto=q;t.inv=Bukkit.createInventory(t,27,"Confirmar exclusao");
        t.inv.setItem(4,botao(material(q.material),q.nome,"O produto sera removido da loja oficial."));
        t.inv.setItem(11,botao(Material.RED_STAINED_GLASS_PANE,"§cConfirmar exclusao"));
        t.inv.setItem(15,botao(Material.LIME_STAINED_GLASS_PANE,"Cancelar"));p.openInventory(t.inv);
    }
    private void executar(Player p,String permissao,String comando){
        exigir(permitido(p)&&p.hasPermission(BASE+permissao)&&p.hasPermission("EconomyShopGUI.reload"),"Voce precisa das permissoes administrativas do EconomyShopGUI e de recarga.");
        economia();
        exigir(Bukkit.getPluginCommand("editshop")!=null,"Comando editshop nao encontrado.");
        // Executa como o jogador: nunca como console nem OP temporario.
        p.closeInventory();
        boolean aceito=p.performCommand("editshop "+comando);
        if(aceito){p.performCommand("sreload");msg(p,"Comando enviado. Confira a resposta do EconomyShopGUI e reabra /lojaadm para verificar.");}
        else msg(p,"Comando nao aceito pelo EconomyShopGUI. Confira a mensagem nativa.");
    }
    private void preco(Player p,Produto q,String campo,long v)throws Exception{
        conferir(q);exigir(campo.equals("buy")||campo.equals("sell"),"Campo invalido.");
        executar(p,"edititem","edititem "+q.categoria.id+" "+q.index+" set "+campo+" "+dinheiro(v));
    }
    private Produto porIndex(Categoria c,String index)throws Exception{
        return produtos(c).stream().filter(x->x.index.equalsIgnoreCase(index)).findFirst().orElseThrow(()->new IllegalArgumentException("Produto nao encontrado. Use o TAB ou menu."));
    }
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        if(!(sender instanceof Player p)){sender.sendMessage("Use dentro do jogo.");return true;}
        if(!permitido(p)){msg(p,"Sem permissao.");return true;}
        try{
            if(args.length==0){menu(p,0);return true;}
            String acao=args[0].toLowerCase(Locale.ROOT);
            if(acao.equals("ajuda")){msg(p,"/lojaadm | adicionar <categoria> <compra> <venda> | preco <categoria> <produto> <compra/venda> <valor> | trocar <categoria> <produto> <material>");return true;}
            exigir(args.length>=2,"Informe a categoria.");Categoria c=categoria(args[1]);
            switch(acao){
                case "adicionar" -> {
                    exigir(args.length==4,"/lojaadm adicionar categoria compra venda");
                    exigir(!p.getInventory().getItemInMainHand().getType().isAir(),"Segure o item na mao.");
                    long compra=cents(args[2]),venda=cents(args[3]);
                    executar(p,"addhanditem","addhanditem "+c.id+" "+dinheiro(compra)+" "+dinheiro(venda));
                }
                case "preco" -> {
                    exigir(args.length==5,"/lojaadm preco categoria produto compra/venda valor");
                    String campo=switch(args[3].toLowerCase(Locale.ROOT)){case "compra"->"buy";case "venda"->"sell";default->throw new IllegalArgumentException("Use compra ou venda.");};
                    preco(p,porIndex(c,args[2]),campo,cents(args[4]));
                }
                case "trocar" -> {
                    exigir(args.length==4,"/lojaadm trocar categoria produto MATERIAL");
                    Produto q=porIndex(c,args[2]);conferir(q);
                    // Nao troque material de geradores, itens personalizados ou itens com metadados especiais.
                    ConfigurationSection i=ler(c.arquivo).getConfigurationSection("pages."+q.index);
                    exigir(i!=null&&i.getKeys(false).stream().allMatch(Set.of("material","buy","sell","stack-size","slot","max-buy","max-sell")::contains),"Item especial: use exclusao e adicionar item da mao, preservando os metadados.");
                    Material m=Material.matchMaterial(args[3]);exigir(m!=null&&m.isItem()&&!m.isAir(),"Material invalido.");
                    executar(p,"edititem","edititem "+c.id+" "+q.index+" set material "+m.name());
                }
                default -> msg(p,"Use /lojaadm ajuda.");
            }
        }catch(Exception e){msg(p,e instanceof IllegalArgumentException?e.getMessage():"Falha ao ler a loja; nenhum arquivo foi editado diretamente.");if(!(e instanceof IllegalArgumentException))plugin.getLogger().warning("Loja oficial: "+e);}
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender,Command cmd,String label,String[] a){
        if(!(sender instanceof Player p)||!permitido(p)||a.length==0)return List.of();
        List<String> r=new ArrayList<>();
        try{
            if(a.length==1)r.addAll(List.of("ajuda","adicionar","preco","trocar"));
            else if(a.length==2)for(Categoria c:categorias())r.add(c.id);
            else if(a.length==3&&(a[0].equalsIgnoreCase("preco")||a[0].equalsIgnoreCase("trocar")))for(Produto q:produtos(categoria(a[1])))r.add(q.index);
            else if(a.length==4&&a[0].equalsIgnoreCase("preco"))r.addAll(List.of("compra","venda"));
            else if(a.length==4&&a[0].equalsIgnoreCase("trocar"))for(Material m:Material.values())if(m.isItem()&&!m.isAir())r.add(m.name());
        }catch(Exception ignored){}
        String prefix=a[a.length-1].toLowerCase(Locale.ROOT);return r.stream().filter(x->x.toLowerCase(Locale.ROOT).startsWith(prefix)).limit(100).toList();
    }
    @EventHandler(priority=EventPriority.HIGHEST) public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Tela)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Tela t))return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p)||!atual(p,t)||e.getClick()!=ClickType.LEFT)return;
        int slot=e.getRawSlot();if(slot<0||slot>=t.inv.getSize()||t.inv.getItem(slot)==null)return;
        Bukkit.getScheduler().runTask(plugin,()->{
            if(!atual(p,t))return;
            try{
                switch(t.tipo){
                    case "categorias" -> {if(t.categorias.containsKey(slot))lista(p,categoria(t.categorias.get(slot).id),0);else if(slot==45||slot==53)menu(p,t.pagina+(slot==45?-1:1));else if(slot==49){p.closeInventory();msg(p,"Segure um item e digite /lojaadm adicionar categoria compra venda. Use TAB.");}}
                    case "produtos" -> {if(t.produtos.containsKey(slot))detalhe(p,conferir(t.produtos.get(slot)),t.pagina);else if(slot==48)menu(p,0);else if(slot==45||slot==53)lista(p,categoria(t.secao),t.pagina+(slot==45?-1:1));else if(slot==49){p.closeInventory();msg(p,"Segure um item e use /lojaadm adicionar "+t.secao+" compra venda");}}
                    case "detalhe" -> {
                        if(slot==22){lista(p,categoria(t.secao),t.pagina);break;}
                        Produto q=conferir(t.produto);
                        if(slot==10||slot==12){String campo=slot==10?"buy":"sell";ajuste(p,q,t.pagina,campo,cents(slot==10?q.compra:q.venda));}
                        else if(slot==14){p.closeInventory();msg(p,"/lojaadm trocar "+t.secao+" "+q.index+" MATERIAL");}
                        else if(slot==16)confirmarExclusao(p,q,t.pagina);
                    }
                    case "ajuste" -> {
                        if(slot==53){p.closeInventory();break;}
                        Produto q=conferir(t.produto);
                        if(slot==45){detalhe(p,q,t.pagina);break;}
                        if(slot==49){preco(p,q,t.campo,t.valor);break;}
                        if(slot==31){p.closeInventory();msg(p,"/lojaadm preco "+t.secao+" "+q.index+" "+(t.campo.equals("buy")?"compra":"venda")+" VALOR");break;}
                        long v=Math.max(0,t.valor);long[] passos={1,100,1000,10000,100000};
                        if(slot==30)v=-100;else if(slot>=11&&slot<=15)v=Math.max(0,v-passos[slot-11]);else if(slot>=20&&slot<=24)v=Math.min(10000000000L,v+passos[slot-20]);else break;
                        ajuste(p,q,t.pagina,t.campo,v);
                    }
                    case "excluir" -> {Produto q=conferir(t.produto);if(slot==15)detalhe(p,q,t.pagina);else if(slot==11)executar(p,"deleteitem","deleteitem "+q.categoria.id+" "+q.index);}
                }
            }catch(Exception ex){msg(p,ex instanceof IllegalArgumentException?ex.getMessage():"Falha ao carregar ou editar. Confira o console.");if(!(ex instanceof IllegalArgumentException))plugin.getLogger().warning("Loja oficial: "+ex);}
        });
    }
}
