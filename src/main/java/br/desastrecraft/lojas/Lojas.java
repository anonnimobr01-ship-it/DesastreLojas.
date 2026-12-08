package br.desastrecraft.lojas;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.*;
import java.lang.reflect.*;
import java.math.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

public final class Lojas extends JavaPlugin implements Listener {
    private final Map<String, Shop> shops = new LinkedHashMap<>();
    private Economy economy;
    private NamespacedKey tag;
    private Path data, pending;
    private ZoneId zone;
    private boolean frozen;
    private Object claimApi;
    private Method getClaimAt;
    private record Listing(ItemStack item, long quantity, long cents) {}
    private static final class Shop {
        String id, name, appearance = "NONE", day = "";
        UUID owner, npc;
        Location location;
        boolean adminRegion;
        Location feeder;
        long gross, fees, net, units, sales;
        List<String> history = new ArrayList<>();
        int discount;
        Map<Integer, Listing> items = new TreeMap<>();
    }
    private static final class PrecosMenu implements InventoryHolder {
        Inventory inv; final String shop; final int page;
        final Map<Integer,Integer> ids=new HashMap<>();
        PrecosMenu(String shop,int page){this.shop=shop;this.page=page;}
        @Override public Inventory getInventory(){return inv;}
    }
    private static final class AjusteMenu implements InventoryHolder {
        Inventory inv; final String shop; final int produto,page,desconto;
        final long base,valor; final boolean compra; final ItemStack item;
        AjusteMenu(Shop s,int produto,int page,Listing l,int desconto,boolean compra,long valor){
            this.shop=s.id;this.produto=produto;this.page=page;this.base=l.cents;
            this.item=l.item.clone();this.desconto=desconto;this.compra=compra;this.valor=valor;
        }
        @Override public Inventory getInventory(){return inv;}
    }
    private static final class GerenciarMenu implements InventoryHolder {
        Inventory inv;
        final String shop;
        GerenciarMenu(String shop) { this.shop=shop; }
        @Override public Inventory getInventory(){ return inv; }
    }
    private static final class DepositMenu implements InventoryHolder {
        Inventory inv; final String shop; final long cents;
        DepositMenu(String shop,long cents){this.shop=shop;this.cents=cents;}
        @Override public Inventory getInventory(){return inv;}
    }
    private static final class Menu implements InventoryHolder {
        Inventory inv;
        final String shop;
        final int page;
        final Map<Integer,Integer> ids = new HashMap<>();
        final Map<Integer,Long> shownPrices = new HashMap<>();
        final Map<Integer,Long> basePrices = new HashMap<>();
        int discount;
        Menu(String shop, int page) { this.shop=shop; this.page=page; }
        @Override public Inventory getInventory(){ return inv; }
    }
    @Override public void onEnable() {
        saveDefaultConfig();
        try { migrarConfiguracao(); }
        catch (Exception e) { getLogger().severe("Nao foi possivel migrar o config.yml: "+e); getServer().getPluginManager().disablePlugin(this); return; }
        tag = new NamespacedKey(this, "shop_id");
        data = getDataFolder().toPath().resolve("shops.yml");
        pending = getDataFolder().toPath().resolve("transacao-pendente.txt");
        if (!getConfig().getBoolean("ativado")) { getLogger().warning("Beta desativada no config.yml (ativado: false)."); getServer().getPluginManager().disablePlugin(this); return; }
        try {
            zone = ZoneId.of(getConfig().getString("fuso-horario", "America/Sao_Paulo"));
            if(!Double.isFinite(getConfig().getDouble("custo-criacao")) || getConfig().getDouble("custo-criacao")<0 || !Double.isFinite(getConfig().getDouble("taxa-venda-percentual")) || getConfig().getDouble("taxa-venda-percentual")<0 || getConfig().getDouble("taxa-venda-percentual")>100) throw new IllegalArgumentException("Valores de economia invalidos");
            var reg = Bukkit.getServicesManager().getRegistration(Economy.class);
            if(reg == null) throw new IllegalStateException("Vault sem provedor de economia");
            economy = reg.getProvider();
            Plugin lc = Bukkit.getPluginManager().getPlugin("LandClaimPlugin");
            if(lc == null || !lc.isEnabled()) throw new IllegalStateException("LandClaimPlugin indisponivel");
            Class<?> api = Class.forName("org.ayosynk.landClaimPlugin.api.LandClaimAPI", true, lc.getClass().getClassLoader());
            claimApi = api.getMethod("getInstance").invoke(null);
            getClaimAt = api.getMethod("getClaimAt", Location.class);
            if(claimApi == null) throw new IllegalStateException("API de claims ainda indisponivel");
            load();
            frozen = Files.exists(pending);
            if(frozen) getLogger().severe("Transacao anterior incompleta. Todas as operacoes bloqueadas; confira transacao-pendente.txt e o manual.");
            Bukkit.getPluginManager().registerEvents(this, this);
            Bukkit.getScheduler().runTaskTimer(this,this::feedAll,200L,200L);
            LojaOficialAdmin oficial=new LojaOficialAdmin(this);
            getCommand("lojaadm").setExecutor(oficial);
            getCommand("lojaadm").setTabCompleter(oficial);
            Bukkit.getPluginManager().registerEvents(oficial,this);
        } catch(Exception | LinkageError e) { getLogger().severe("Inicializacao bloqueada: " + e); Bukkit.getPluginManager().disablePlugin(this); }
    }
    // Migra apenas o arquivo de configuracao, nunca o estoque ou os IDs persistentes.
    private void migrarConfiguracao() throws IOException {
        var c = getConfig();
        Map<String,String> chaves = Map.of(
            "enabled", "ativado",
            "creation-cost", "custo-criacao",
            "max-shops-per-player", "maximo-lojas-por-jogador",
            "sale-tax-percent", "taxa-venda-percentual",
            "max-discount-percent", "desconto-maximo-percentual",
            "timezone", "fuso-horario",
            "interaction-distance", "distancia-interacao",
            "max-unit-price", "preco-maximo-unitario"
        );
        if (chaves.keySet().stream().noneMatch(k -> c.contains(k,true))) return;
        Path original = getDataFolder().toPath().resolve("config.yml");
        Path backup = original.resolveSibling("config.yml.antes-portugues-"+System.currentTimeMillis()+".bak");
        Files.copy(original,backup);
        for (var entry:chaves.entrySet()) {
            if (c.contains(entry.getKey(),true)) {
                if (!c.contains(entry.getValue(),true)) c.set(entry.getValue(),c.get(entry.getKey()));
                c.set(entry.getKey(),null);
            }
        }
        c.setComments("ativado",List.of("Ative somente apos validar o plugin em um servidor de testes."));
        c.setComments("custo-criacao",List.of("Custo em moedas para criar cada NPC comerciante."));
        c.setComments("maximo-lojas-por-jogador",List.of("Quantidade maxima de lojas de cada jogador."));
        c.setComments("taxa-venda-percentual",List.of("Percentual retido pelo servidor em cada venda."));
        c.setComments("desconto-maximo-percentual",List.of("Limite de desconto diario escolhido pelo dono (0 a 45)."));
        c.setComments("fuso-horario",List.of("Fuso usado para encerrar promocoes a meia-noite."));
        c.setComments("distancia-interacao",List.of("Distancia maxima em blocos para interagir com a loja."));
        c.setComments("preco-maximo-unitario",List.of("Preco maximo de um item em moedas; nao limita o estoque."));
        saveConfig();
        getLogger().info("Configuracao migrada para portugues. Backup: "+backup.getFileName());
    }
    private void load() throws Exception {
        if(!Files.exists(data)) return;
        YamlConfiguration y = new YamlConfiguration(); y.load(data.toFile());
        var root = y.getConfigurationSection("shops"); if(root == null) return;
        for(String id : root.getKeys(false)) {
            var s = root.getConfigurationSection(id); if(s == null) throw new IOException("Loja invalida " + id);
            Shop a = new Shop(); a.id=id; a.owner=UUID.fromString(s.getString("owner")); a.npc=UUID.fromString(s.getString("npc"));
            a.name=s.getString("name"); a.location=s.getLocation("location"); if(a.location==null) throw new IOException("Local invalido " + id);
            a.appearance=s.getString("appearance","NONE"); a.day=s.getString("day", ""); a.discount=s.getInt("discount"); a.adminRegion=s.getBoolean("admin-region");
            a.feeder=s.getLocation("feeder"); a.gross=s.getLong("finance.gross"); a.fees=s.getLong("finance.fees"); a.net=s.getLong("finance.net"); a.units=s.getLong("finance.units"); a.sales=s.getLong("finance.sales"); a.history=new ArrayList<>(s.getStringList("finance.history"));
            var items=s.getConfigurationSection("items"); if(items!=null) for(String k:items.getKeys(false)) {
                var i=items.getConfigurationSection(k); ItemStack item=i.getItemStack("item"); long q=i.getLong("quantity"), c=i.getLong("cents");
                if(item==null || item.getType().isAir() || q<0 || c<1) throw new IOException("Estoque invalido " + id + "/"+k);
                a.items.put(Integer.parseInt(k),new Listing(item,q,c));
            }
            shops.put(id,a);
        }
    }
    private void save() throws IOException {
        YamlConfiguration y=new YamlConfiguration();
        for(Shop a:shops.values()) {
            String p="shops."+a.id+".";
            y.set(p+"owner",a.owner.toString()); y.set(p+"npc",a.npc.toString()); y.set(p+"name",a.name); y.set(p+"location",a.location);
            y.set(p+"appearance",a.appearance); y.set(p+"day",a.day); y.set(p+"discount",a.discount); y.set(p+"admin-region",a.adminRegion);
            y.set(p+"feeder",a.feeder); y.set(p+"finance.gross",a.gross); y.set(p+"finance.fees",a.fees); y.set(p+"finance.net",a.net); y.set(p+"finance.units",a.units); y.set(p+"finance.sales",a.sales); y.set(p+"finance.history",a.history);
            for(var entry:a.items.entrySet()) { String k=p+"items."+entry.getKey()+"."; Listing l=entry.getValue(); y.set(k+"item",l.item); y.set(k+"quantity",l.quantity); y.set(k+"cents",l.cents); }
        }
        Path temp=data.resolveSibling("shops.yml.tmp");
        Files.writeString(temp,y.saveToString());
        try(var channel=java.nio.channels.FileChannel.open(temp,StandardOpenOption.WRITE)){channel.force(true);}
        Files.move(temp,data,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    private void begin(String detail) throws IOException {
        if(frozen) throw new IOException("Comercio suspenso");
        Files.writeString(pending,Instant.now()+"\n"+detail+"\n",StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
        try(var channel=java.nio.channels.FileChannel.open(pending,StandardOpenOption.WRITE)){channel.force(true);}
    }
    private void finish() throws IOException { save(); Files.delete(pending); }
    private void cancel() throws IOException { Files.delete(pending); }
    private void fault(Exception e) { frozen=true; getLogger().severe("Operacoes suspensas: "+e); }
    private boolean protectedRegion(Location l) {
        var set=WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery().getApplicableRegions(BukkitAdapter.adapt(l));
        // Virtual sets are a fail-closed condition (e.g. region load failure).
        return set.isVirtual() || set.getRegions().stream().anyMatch(r -> !r.getId().equalsIgnoreCase("__global__"));
    }
    private boolean ownedClaim(Location l,UUID owner) {
        try { Object profile=getClaimAt.invoke(claimApi,l); return profile!=null && owner.equals(profile.getClass().getMethod("getOwnerId").invoke(profile)); }
        catch(Exception | LinkageError e){ getLogger().warning("Consulta de claim falhou: "+e); return false; }
    }
    private boolean valid(Shop s){ return s.adminRegion ? protectedRegion(s.location) : !protectedRegion(s.location) && ownedClaim(s.location,s.owner); }
    private String today(){return LocalDate.now(zone).toString();}
    private int discount(Shop s){return today().equals(s.day)?Math.max(0,Math.min(45,s.discount)):0;}
    private long amount(String input){long n=Long.parseLong(input); if(n<1 || n>Integer.MAX_VALUE) throw new IllegalArgumentException("Quantidade invalida");return n;}
    private long price(String input){long c=new BigDecimal(input.replace(',','.')).setScale(2,RoundingMode.UNNECESSARY).movePointRight(2).longValueExact(); if(c<1 || c>getConfig().getDouble("preco-maximo-unitario")*100) throw new IllegalArgumentException("Preco invalido");return c;}
    private long total(Shop s,Listing l,long qty){return BigDecimal.valueOf(l.cents).multiply(BigDecimal.valueOf(qty)).multiply(BigDecimal.valueOf(100-discount(s))).divide(BigDecimal.valueOf(100),0,RoundingMode.HALF_UP).max(BigDecimal.ONE).longValueExact();}
    private long tax(long total){return BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(getConfig().getDouble("taxa-venda-percentual"))).divide(BigDecimal.valueOf(100),0,RoundingMode.HALF_UP).longValueExact();}
    private String money(long cents){return BigDecimal.valueOf(cents,2).toPlainString();}
    private double coins(long cents){return cents/100.0;}
    private void msg(Player p,String s){p.sendMessage("§6[DesastreLojas] §f"+s);}
    private void require(boolean b,String s){if(!b)throw new IllegalArgumentException(s);}
    private static String apelido(String nome) {
        return java.text.Normalizer.normalize(nome.trim(), java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "").replaceAll("[\\s_]+", "_").toLowerCase(Locale.ROOT);
    }
    private boolean perto(Player p, Shop s) {
        return p.getWorld().equals(s.location.getWorld()) &&
            p.getLocation().distanceSquared(s.location) <= Math.pow(getConfig().getDouble("distancia-interacao",6),2);
    }
    private String nomeDono(Shop s) {
        String n=Bukkit.getOfflinePlayer(s.owner).getName();
        return n==null?s.owner.toString():n;
    }
    private boolean nomeDisponivel(UUID dono, String nome, Shop ignorar) {
        String a=apelido(nome);
        if(a.isBlank() || a.contains(":") || a.contains("§") || a.length()>32) return false;
        return shops.values().stream().noneMatch(s -> s!=ignorar &&
            (s.id.equalsIgnoreCase(a) || (s.owner.equals(dono) && apelido(s.name).equals(a))));
    }
    private String referencia(Shop s) {
        String a=apelido(s.name);
        long iguais=shops.values().stream().filter(o -> o.owner.equals(s.owner)&&apelido(o.name).equals(a)).count();
        if(iguais>1 || a.contains(":") || a.isBlank() || (shops.containsKey(a)&&!a.equals(s.id))) return s.id;
        return a;
    }
    private String referenciaCliente(Shop s) {
        String ref=referencia(s);
        if(ref.equals(s.id)) return ref;
        long iguais=shops.values().stream().filter(o -> apelido(o.name).equals(ref)).count();
        return iguais>1 ? nomeDono(s)+":"+ref : ref;
    }
    private String resolverLoja(Player p,String entrada,boolean somenteDono) {
        // IDs antigos continuam aceitos, inclusive nos menus internos.
        Shop direta=shops.get(entrada.toLowerCase(Locale.ROOT));
        if(direta!=null && (!somenteDono || direta.owner.equals(p.getUniqueId()))) return direta.id;
        String[] partes=entrada.split(":",2);
        String nome=apelido(partes[partes.length-1]);
        List<Shop> candidatas=shops.values().stream()
            .filter(o -> !somenteDono || o.owner.equals(p.getUniqueId()))
            .filter(o -> partes.length==1 || nomeDono(o).equalsIgnoreCase(partes[0]) || o.owner.toString().equalsIgnoreCase(partes[0]))
            .filter(o -> apelido(o.name).equals(nome)).toList();
        if(candidatas.size()>1 && !somenteDono) {
            List<Shop> proximas=candidatas.stream().filter(o -> perto(p,o)).toList();
            if(proximas.size()==1) return proximas.getFirst().id;
            if(!proximas.isEmpty()) candidatas=proximas;
        }
        require(!candidatas.isEmpty(),"Loja nao encontrada. Use /loja lista ou clique no NPC.");
        if(candidatas.size()>1) {
            String opcoes=candidatas.stream().map(o->nomeDono(o)+":"+apelido(o.name)+" (ID antigo "+o.id+")").collect(java.util.stream.Collectors.joining(", "));
            throw new IllegalArgumentException("Nome ambiguo. Escolha: "+opcoes);
        }
        return candidatas.getFirst().id;
    }
    private static final Set<String> GERENCIAMENTO_REMOTO=Set.of("configurar","gerenciar","editar","financas","historico","desconto","preco","nome","aparencia","remover","desvincular");
    private Shop shop(Player p,String id,boolean owner,boolean requireClaim){
        return shop(p,id,owner,requireClaim,true);
    }
    private Shop shop(Player p,String id,boolean owner,boolean requireClaim,boolean requireNear){
        Shop s=shops.get(id);require(s!=null,"Loja inexistente.");
        if(owner) require(s.owner.equals(p.getUniqueId()),"Apenas o dono pode fazer isso.");
        if(requireNear || !owner) require(perto(p,s),"Aproxime-se do NPC para esta operacao.");
        if(requireClaim) require(valid(s),"Loja suspensa: terreno nao pertence mais ao dono ou esta protegido.");
        return s;
    }
    private Listing listing(Shop s,String id){Listing l=s.items.get(Integer.parseInt(id));require(l!=null,"Produto inexistente.");return l;}
    private static final Map<String,String> NOMES_MATERIAIS=Map.ofEntries(
        Map.entry("ferro","IRON_INGOT"),Map.entry("ouro","GOLD_INGOT"),Map.entry("diamante","DIAMOND"),
        Map.entry("esmeralda","EMERALD"),Map.entry("carvao","COAL"),Map.entry("trigo","WHEAT"),
        Map.entry("cenoura","CARROT"),Map.entry("batata","POTATO"),Map.entry("pedra","STONE"),
        Map.entry("pedregulho","COBBLESTONE"),Map.entry("areia","SAND"),Map.entry("madeira","OAK_LOG"),
        Map.entry("polvora","GUNPOWDER"),Map.entry("pao","BREAD"),Map.entry("cobre","COPPER_INGOT"),
        Map.entry("redstone","REDSTONE"),Map.entry("lapis_lazuli","LAPIS_LAZULI"),Map.entry("barra_de_ferro","IRON_INGOT"),
        Map.entry("barra_de_ouro","GOLD_INGOT"),Map.entry("perola_do_ender","ENDER_PEARL"),Map.entry("cana_de_acucar","SUGAR_CANE"),
        Map.entry("osso","BONE"),Map.entry("linha","STRING"),Map.entry("couro","LEATHER"),Map.entry("ovo","EGG"));
    private String nomeProduto(Listing l){
        ItemMeta meta=l.item.getItemMeta();
        if(meta!=null&&meta.hasDisplayName())return meta.getDisplayName();
        String mat=l.item.getType().name();
        return NOMES_MATERIAIS.entrySet().stream().filter(e->e.getValue().equals(mat)).map(Map.Entry::getKey)
            .sorted(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder())).findFirst().orElse(mat.toLowerCase(Locale.ROOT));
    }
    private int resolverProduto(Shop s,String entrada){
        if(entrada.matches("[0-9]+")){int id=Integer.parseInt(entrada);listing(s,entrada);return id;}
        String nome=apelido(entrada);
        String material=NOMES_MATERIAIS.getOrDefault(nome,nome.toUpperCase(Locale.ROOT));
        List<Integer> ids=s.items.entrySet().stream().filter(e->e.getValue().item.getType().name().equals(material)
            || apelido(nomeProduto(e.getValue())).equals(nome)).map(Map.Entry::getKey).toList();
        require(!ids.isEmpty(),"Produto nao encontrado. Use TAB ou escolha no menu.");
        require(ids.size()==1,"Existem produtos parecidos. Escolha pelo menu ou pelo numero: "+ids);
        return ids.getFirst();
    }
    private String referenciaProduto(Shop s,int id){
        String n=apelido(nomeProduto(s.items.get(id)));
        if(n.isBlank()||n.matches("[0-9]+")||n.contains("§"))return ""+id;
        try {return resolverProduto(s,n)==id?n:""+id;}catch(IllegalArgumentException e){return ""+id;}
    }
    private void alterarPreco(Shop s,int id,long cents)throws IOException{
        Listing l=listing(s,""+id);
        s.items.put(id,new Listing(l.item,l.quantity,cents));save();
    }
    private boolean canFit(Player p,ItemStack item,long amount){
        long space=0; for(ItemStack i:p.getInventory().getStorageContents()){if(i==null || i.getType().isAir()) space+=item.getMaxStackSize(); else if(i.isSimilar(item)) space+=Math.max(0,item.getMaxStackSize()-i.getAmount()); if(space>=amount)return true;}return false;
    }
    private void give(Player p,ItemStack item,long amount){while(amount>0){ItemStack part=item.clone();int n=(int)Math.min(amount,part.getMaxStackSize());part.setAmount(n);if(!p.getInventory().addItem(part).isEmpty())throw new IllegalStateException("Inventario mudou durante operacao");amount-=n;}p.saveData();}
    private Villager npc(Shop s){Entity e=Bukkit.getEntity(s.npc);return e instanceof Villager v && s.id.equals(v.getPersistentDataContainer().get(tag,PersistentDataType.STRING))?v:null;}
    // Procura exclusivamente o UUID e a etiqueta persistente da loja.
    // Nao gera chunks novas nem deixa tickets permanentes.
    private final Map<UUID,Long> ultimaCargaRemota=new HashMap<>();
    private Villager localizarNpc(Player p,Shop s) {
        Villager existente=npc(s);
        if(existente!=null && existente.isValid()) return existente;
        World w=s.location.getWorld();
        require(w!=null,"Mundo da loja indisponivel. Nenhum dado foi alterado.");
        int x=s.location.getBlockX()>>4,z=s.location.getBlockZ()>>4;
        long agora=System.nanoTime();
        Long ultima=ultimaCargaRemota.get(p.getUniqueId());
        require(ultima==null || agora-ultima>=3_000_000_000L,"Aguarde 3 segundos entre buscas de NPCs distantes.");
        ultimaCargaRemota.put(p.getUniqueId(),agora);
        require(w.isChunkGenerated(x,z),"Chunk da loja nao encontrada. Contate a administracao.");
        Chunk chunk=w.getChunkAt(x,z,false);
        require(chunk!=null && chunk.isLoaded(),"Nao foi possivel carregar a chunk da loja.");
        for(Entity e:chunk.getEntities()) {
            if(e instanceof Villager v && v.isValid() && s.npc.equals(v.getUniqueId()) &&
               s.id.equals(v.getPersistentDataContainer().get(tag,PersistentDataType.STRING))) return v;
        }
        throw new IllegalArgumentException("NPC nao encontrado na chunk registrada. Loja e dados preservados; contate a administracao.");
    }
    @EventHandler public void limparBuscaRemota(PlayerQuitEvent e) { ultimaCargaRemota.remove(e.getPlayer().getUniqueId()); }
    private void configure(Villager v, Shop s){v.setAI(false);v.setInvulnerable(true);v.setPersistent(true);v.setRemoveWhenFarAway(false);v.setSilent(true);v.setCollidable(false);v.setCanPickupItems(false);v.setCustomName(s.name);v.setCustomNameVisible(true);v.getPersistentDataContainer().set(tag,PersistentDataType.STRING,s.id);v.setProfession(Villager.Profession.valueOf(s.appearance));}
    private void create(Player p,String name)throws Exception{
        require(p.getGameMode()==GameMode.SURVIVAL,"Crie em modo survival.");
        require(name.length()<=32 && !name.isBlank() && !name.contains("§"),"Nome de 1 a 32 caracteres, sem codigos de cor.");
        require(nomeDisponivel(p.getUniqueId(),name,null),"Voce ja tem uma loja com esse nome, ou o nome e invalido. Nao use dois-pontos.");
        Location l=p.getLocation().clone();l.setPitch(0);l.setX(l.getBlockX()+0.5);l.setZ(l.getBlockZ()+0.5);
        boolean region=protectedRegion(l);require(region?p.hasPermission("desastrelojas.admin"):ownedClaim(l,p.getUniqueId()),"Crie no seu proprio claim; regioes WorldGuard apenas para ADM.");
        require(shops.values().stream().filter(s->s.owner.equals(p.getUniqueId())).count()<getConfig().getInt("maximo-lojas-por-jogador",5),"Limite de lojas atingido.");
        require(shops.values().stream().noneMatch(s->s.location.getWorld().equals(l.getWorld())&&s.location.distanceSquared(l)<4),"Muito perto de outra loja.");
        require(l.getBlock().isPassable() && l.clone().add(0,1,0).getBlock().isPassable() && l.clone().add(0,-1,0).getBlock().getType().isSolid(),"Escolha um piso solido e espaco livre.");
        Shop s=new Shop();s.id=UUID.randomUUID().toString().substring(0,8);require(!shops.containsKey(s.id),"Tente novamente.");s.owner=p.getUniqueId();s.name=name;s.location=l;s.adminRegion=region;
        double cost=getConfig().getDouble("custo-criacao",1000);begin("CRIAR "+s.id+" dono="+s.owner+" custo="+cost);
        if(!economy.withdrawPlayer(p,cost).transactionSuccess()){cancel();msg(p,"Saldo insuficiente ou economia indisponivel.");return;}
        Villager v=l.getWorld().spawn(l,Villager.class, entity -> configure(entity,s));s.npc=v.getUniqueId();if(!v.isValid())throw new IOException("NPC nao foi criado; verificar debito");shops.put(s.id,s);finish();msg(p,"Loja criada: "+s.name+". /loja configurar "+referencia(s));
    }
    private void deposit(Player p,Shop s,long cents)throws Exception{
        depositSlot(p,s,cents,p.getInventory().getHeldItemSlot());
    }
    private void depositSlot(Player p,Shop s,long cents,int slot)throws Exception {
        require(p.getGameMode()==GameMode.SURVIVAL,"Deposite em survival."); require(slot>=0&&slot<36,"Use o inventario principal."); ItemStack hand=p.getInventory().getItem(slot);require(hand!=null&&!hand.getType().isAir(),"Selecione itens reais.");
        ItemStack item=hand.clone();int q=item.getAmount();item.setAmount(1);Integer id=s.items.entrySet().stream().filter(e->e.getValue().item.isSimilar(item)).map(Map.Entry::getKey).findFirst().orElse(null);
        if(id==null){id=s.items.isEmpty()?1:Math.addExact(Collections.max(s.items.keySet()),1);} Listing old=s.items.get(id);long count=Math.addExact(old==null?0:old.quantity,q);
        begin("DEPOSITO loja="+s.id+" produto="+id+" dono="+s.owner+" qtd="+q+" item="+item.getType()+" estoqueAnterior="+(old==null?0:old.quantity));
        p.getInventory().setItem(slot,null);p.saveData();s.items.put(id,new Listing(item,count,cents));finish();msg(p,"Produto #"+id+": estoque "+count+", preco "+money(cents));
    }
    private void withdraw(Player p,Shop s,int id,long q)throws Exception{
        Listing l=listing(s,""+id);require(q<=l.quantity,"Estoque insuficiente.");require(canFit(p,l.item,q),"Sem espaco no inventario.");require(p.getGameMode()==GameMode.SURVIVAL,"Retire em survival.");
        begin("RETIRADA loja="+s.id+" produto="+id+" dono="+s.owner+" qtd="+q+" estoqueAnterior="+l.quantity);give(p,l.item,q);s.items.put(id,new Listing(l.item,l.quantity-q,l.cents));finish();msg(p,"Itens retirados.");
    }
    private void buy(Player p,Shop s,int id,long q)throws Exception{
        require(!s.owner.equals(p.getUniqueId()),"Use retirar para sua propria loja.");require(p.getGameMode()==GameMode.SURVIVAL,"Compre em survival.");Listing l=listing(s,""+id);require(q<=l.quantity,"Estoque insuficiente.");require(canFit(p,l.item,q),"Sem espaco no inventario.");
        long sum=total(s,l,q),fee=tax(sum),net=sum-fee; require(sum<=100000000000L,"Valor da transacao muito alto.");
        long nextGross=Math.addExact(s.gross,sum), nextFees=Math.addExact(s.fees,fee), nextNet=Math.addExact(s.net,net), nextUnits=Math.addExact(s.units,q), nextSales=Math.addExact(s.sales,1);
        OfflinePlayer seller=Bukkit.getOfflinePlayer(s.owner);
        begin("VENDA loja="+s.id+" produto="+id+" comprador="+p.getUniqueId()+" vendedor="+s.owner+" qtd="+q+" bruto="+money(sum)+" liquido="+money(net)+" estoqueAnterior="+l.quantity);
        if(!economy.withdrawPlayer(p,coins(sum)).transactionSuccess()){cancel();msg(p,"Saldo insuficiente ou economia indisponivel.");return;}
        if(net>0&&!economy.depositPlayer(seller,coins(net)).transactionSuccess()){
            if(!economy.depositPlayer(p,coins(sum)).transactionSuccess())throw new IOException("Falha de estorno da venda");cancel();msg(p,"Pagamento ao vendedor falhou. Compra estornada.");return;
        }
        give(p,l.item,q);s.items.put(id,new Listing(l.item,l.quantity-q,l.cents)); s.gross=nextGross;s.fees=nextFees;s.net=nextNet;s.units=nextUnits;s.sales=nextSales; s.history.add(Instant.now()+" | #"+id+" x"+q+" | bruto "+money(sum)+" | taxa "+money(fee)+" | liquido "+money(net)); if(s.history.size()>100)s.history.remove(0); finish();msg(p,"Compra concluida por "+money(sum)+" moedas.");
        Player online=Bukkit.getPlayer(s.owner);if(online!=null)msg(online,"Venda em "+s.name+": +"+money(net)+" moedas (taxa "+money(fee)+").");
    }
    private void openDeposit(Player p,Shop s,long cents){
        DepositMenu m=new DepositMenu(s.id,cents);m.inv=Bukkit.createInventory(m,27,"Depositar: "+s.name);
        m.inv.setItem(13,button(Material.PAPER,"Clique numa pilha no seu inventario; preco "+money(cents)));p.openInventory(m.inv);
    }
    private void finance(Player p,Shop s,boolean history){
        msg(p,s.name+" | vendas: "+s.sales+" | itens vendidos: "+s.units);
        msg(p,"Bruto: "+money(s.gross)+" | taxas: "+money(s.fees)+" | liquido: "+money(s.net));
        msg(p,"Saldo atual Vault: "+economy.getBalance(p)+" moedas. Liquido e receita, nao lucro apos custos.");
        if(history)for(String line:s.history.subList(Math.max(0,s.history.size()-10),s.history.size()))msg(p,line);
    }
    private void bindFeeder(Player p,Shop s)throws Exception{
        require(!s.adminRegion,"Abastecimento automatico indisponivel em regioes administrativas.");
        var b=p.getTargetBlockExact(5);require(b!=null&&b.getState() instanceof org.bukkit.block.Barrel,"Olhe para um barril a ate 5 blocos.");
        Location l=b.getLocation();require(l.getWorld().equals(s.location.getWorld())&&l.distanceSquared(s.location)<=36,"Barril a ate 6 blocos do NPC.");
        require(!protectedRegion(l)&&ownedClaim(l,s.owner),"O barril deve estar no seu proprio claim.");
        require(shops.values().stream().noneMatch(o->o!=s&&l.equals(o.feeder)),"Barril ja vinculado a outra loja.");
        var barrel=(org.bukkit.block.Barrel)b.getState();String previous=barrel.getPersistentDataContainer().get(tag,PersistentDataType.STRING);
        require(previous==null||previous.equals(s.id),"Barril ja marcado. Use outro barril.");
        barrel.getPersistentDataContainer().set(tag,PersistentDataType.STRING,s.id);require(barrel.update(false,false),"Nao foi possivel vincular barril.");s.feeder=l;save();msg(p,"Barril vinculado. Funis podem abastecer produtos ja cadastrados.");
    }
    private void feedAll(){
        if(frozen)return;
        for(Shop s:shops.values()){
            if(frozen)return;if(s.feeder==null||s.adminRegion)continue;
            try{
                Location l=s.feeder;World w=l.getWorld();if(w==null||!w.isChunkLoaded(l.getBlockX()>>4,l.getBlockZ()>>4)||!w.isChunkLoaded(s.location.getBlockX()>>4,s.location.getBlockZ()>>4))continue;
                if(!valid(s)||protectedRegion(l)||!ownedClaim(l,s.owner))continue;
                if(!(l.getBlock().getState() instanceof org.bukkit.block.Barrel b)||!s.id.equals(b.getPersistentDataContainer().get(tag,PersistentDataType.STRING)))continue;
                Inventory inv=b.getInventory();int transferred=0;
                for(int slot=0;slot<inv.getSize()&&transferred<4;slot++){
                    ItemStack item=inv.getItem(slot);if(item==null||item.getType().isAir())continue;
                    Integer id=s.items.entrySet().stream().filter(e->e.getValue().item.isSimilar(item)).map(Map.Entry::getKey).findFirst().orElse(null);if(id==null)continue;
                    Listing old=s.items.get(id);long count=Math.addExact(old.quantity,item.getAmount());
                    begin("FUNIL loja="+s.id+" produto="+id+" barril="+l+" slot="+slot+" qtd="+item.getAmount()+" estoqueAnterior="+old.quantity);
                    inv.setItem(slot,null);s.items.put(id,new Listing(old.item,count,old.cents));finish();transferred++;
                }
            }catch(Exception e){fault(e);return;}
        }
    }
    private void open(Player p,Shop s,int page){
        List<Integer> keys=new ArrayList<>(s.items.keySet());int max=Math.max(0,(keys.size()-1)/45);page=Math.max(0,Math.min(page,max));Menu m=new Menu(s.id,page);m.discount=discount(s);m.inv=Bukkit.createInventory(m,54,"Loja: "+s.name);
        for(int slot=0;slot<45 && page*45+slot<keys.size();slot++){int id=keys.get(page*45+slot);Listing l=s.items.get(id);ItemStack icon=l.item.clone();ItemMeta meta=icon.getItemMeta();if(meta!=null){List<String> lore=new ArrayList<>();if(meta.hasLore()&&meta.getLore()!=null)lore.addAll(meta.getLore());lore.add("§eProduto #"+id+" | estoque: "+l.quantity);lore.add("§aPreco: "+money(total(s,l,1))+" moedas (desconto "+discount(s)+"%)");lore.add("§7Clique: escolher quantidade e confirmar");lore.add("§7Shift + clique: sugerir uma pilha");meta.setLore(lore);icon.setItemMeta(meta);}m.ids.put(slot,id);m.shownPrices.put(slot,total(s,l,1));m.basePrices.put(slot,l.cents);m.inv.setItem(slot,icon);}
        if(page>0)m.inv.setItem(45,button(Material.ARROW,"Pagina anterior"));if(page<max)m.inv.setItem(53,button(Material.ARROW,"Proxima pagina"));m.inv.setItem(49,button(Material.PAPER,"Loja: "+referenciaCliente(s)+" | /loja ajuda"));p.openInventory(m.inv);
    }
    private ItemStack informacao(ItemStack original,List<String> detalhes){
        ItemStack icon=original.clone();icon.setAmount(1);ItemMeta meta=icon.getItemMeta();
        if(meta!=null){List<String> lore=new ArrayList<>();if(meta.hasLore()&&meta.getLore()!=null)lore.addAll(meta.getLore());lore.addAll(detalhes);meta.setLore(lore);icon.setItemMeta(meta);}return icon;
    }
    private void abrirPrecos(Player p,Shop s,int page){
        require(s.owner.equals(p.getUniqueId()),"Apenas o dono pode alterar precos.");
        List<Integer> keys=new ArrayList<>(s.items.keySet());int max=Math.max(0,(keys.size()-1)/45);
        page=Math.max(0,Math.min(page,max));PrecosMenu m=new PrecosMenu(s.id,page);
        m.inv=Bukkit.createInventory(m,54,"Precos: "+s.name);
        for(int slot=0;slot<45&&page*45+slot<keys.size();slot++){
            int id=keys.get(page*45+slot);Listing l=s.items.get(id);m.ids.put(slot,id);
            m.inv.setItem(slot,informacao(l.item,List.of("§eProduto #"+id+" | Estoque: "+l.quantity,
                "§aPreco unitario: "+money(l.cents)+" moedas","§7Clique para editar o preco")));
        }
        if(page>0)m.inv.setItem(45,button(Material.ARROW,"Pagina anterior"));
        if(page<max)m.inv.setItem(53,button(Material.ARROW,"Proxima pagina"));
        m.inv.setItem(49,button(Material.BOOK,"Voltar ao gerenciamento"));p.openInventory(m.inv);
    }
    private long limitePreco(){return Math.max(1,Math.min(100000000000L,(long)(getConfig().getDouble("preco-maximo-unitario")*100)));}
    private long limiteQuantidade(Player p,Listing l){
        long espaco=0;
        for(ItemStack i:p.getInventory().getStorageContents()){
            if(i==null||i.getType().isAir())espaco+=l.item.getMaxStackSize();
            else if(i.isSimilar(l.item))espaco+=Math.max(0,l.item.getMaxStackSize()-i.getAmount());
        }
        return Math.min(l.quantity,espaco);
    }
    private void abrirAjuste(Player p,Shop s,int id,int page,boolean compra,long valor){
        Listing l=listing(s,""+id);
        if(compra){require(!s.owner.equals(p.getUniqueId()),"Use o gerenciamento para sua propria loja.");
            require(p.getGameMode()==GameMode.SURVIVAL,"Compre em survival.");
            long max=limiteQuantidade(p,l);require(max>0,"Sem estoque ou espaco no inventario.");valor=Math.max(1,Math.min(max,valor));
        }else{require(s.owner.equals(p.getUniqueId()),"Apenas o dono pode alterar precos.");valor=Math.max(1,Math.min(limitePreco(),valor));}
        AjusteMenu m=new AjusteMenu(s,id,page,l,discount(s),compra,valor);
        m.inv=Bukkit.createInventory(m,54,compra?"Quantidade: "+s.name:"Editar preco: "+s.name);
        if(compra){
            m.inv.setItem(4,informacao(l.item,List.of("§eQuantidade: "+valor,"§eEstoque: "+l.quantity,
                "§aTotal: "+money(total(s,l,valor))+" moedas","§7Saldo: "+economy.getBalance(p))));
            int[] valores={1,8,16,32,64};for(int i=0;i<valores.length;i++)m.inv.setItem(11+i,button(Material.PAPER,"Quantidade: "+valores[i]));
            m.inv.setItem(20,button(Material.RED_STAINED_GLASS_PANE,"-10 itens"));
            m.inv.setItem(21,button(Material.RED_STAINED_GLASS_PANE,"-1 item"));
            m.inv.setItem(23,button(Material.LIME_STAINED_GLASS_PANE,"+1 item"));
            m.inv.setItem(24,button(Material.LIME_STAINED_GLASS_PANE,"+10 itens"));
            m.inv.setItem(31,button(Material.CHEST,"Maximo que cabe no inventario"));
        }else{
            m.inv.setItem(4,informacao(l.item,List.of("§7Preco anterior: "+money(l.cents),
                "§aNovo preco unitario: "+money(valor)+" moedas","§7Desconto diario continua separado")));
            long[] passos={1,100,1000,10000,100000};
            for(int i=0;i<passos.length;i++){
                m.inv.setItem(11+i,button(Material.RED_STAINED_GLASS_PANE,"-"+money(passos[i])+" moedas"));
                m.inv.setItem(20+i,button(Material.LIME_STAINED_GLASS_PANE,"+"+money(passos[i])+" moedas"));
            }
            m.inv.setItem(31,button(Material.PAPER,"Preco exato: veja o comando no chat"));
        }
        m.inv.setItem(45,button(Material.ARROW,"Voltar sem confirmar"));
        m.inv.setItem(49,button(Material.EMERALD,compra?"§aConfirmar compra: "+money(total(s,l,valor)):"§aSalvar preco: "+money(valor)));
        m.inv.setItem(53,button(Material.BARRIER,"Cancelar"));p.openInventory(m.inv);
    }
    private boolean menuAtual(Player p,InventoryHolder m){
        return p.isOnline()&&!frozen&&p.hasPermission("desastrelojas.usar")&&p.getOpenInventory().getTopInventory().getHolder()==m;
    }
    private void cliquePrecos(InventoryClickEvent e,PrecosMenu m){
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p)||!menuAtual(p,m)||e.getClick()!=ClickType.LEFT)return;
        int slot=e.getRawSlot();if(!m.ids.containsKey(slot)&&!Set.of(45,49,53).contains(slot))return;
        Bukkit.getScheduler().runTask(this,()->{
            if(!menuAtual(p,m))return;
            try{Shop s=shop(p,m.shop,true,true,false);
                if(slot==49)abrirGerenciamento(p,s);
                else if(slot==45||slot==53)abrirPrecos(p,s,m.page+(slot==45?-1:1));
                else{int id=m.ids.get(slot);Listing l=listing(s,""+id);abrirAjuste(p,s,id,m.page,false,l.cents);}
            }catch(IllegalArgumentException ex){msg(p,ex.getMessage());}
        });
    }
    private void cliqueAjuste(InventoryClickEvent e,AjusteMenu m){
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p)||!menuAtual(p,m)||e.getClick()!=ClickType.LEFT)return;
        int slot=e.getRawSlot();if(slot<0||slot>=54||slot==4||m.inv.getItem(slot)==null)return;
        Bukkit.getScheduler().runTask(this,()->{
            if(!menuAtual(p,m))return;
            try{
                if(slot==53){p.closeInventory();return;}
                Shop s=shop(p,m.shop,!m.compra,true,m.compra);
                if(slot==45){if(m.compra)open(p,s,m.page);else abrirPrecos(p,s,m.page);return;}
                Listing l=listing(s,""+m.produto);
                require(l.item.isSimilar(m.item)&&l.cents==m.base&&(!m.compra||discount(s)==m.desconto),
                    "Produto ou preco mudou. Feche e reabra o menu.");
                if(slot==49){
                    if(m.compra){require(m.valor<=limiteQuantidade(p,l),"Estoque ou espaco mudou. Reabra a loja.");buy(p,s,m.produto,m.valor);if(!frozen)open(p,s,m.page);}
                    else{alterarPreco(s,m.produto,price(money(m.valor)));msg(p,"Preco salvo: "+money(m.valor)+" moedas por unidade.");abrirPrecos(p,s,m.page);}
                    return;
                }
                long novo=m.valor;
                if(m.compra){
                    if(slot>=11&&slot<=15)novo=new int[]{1,8,16,32,64}[slot-11];
                    else if(slot==20)novo-=10;else if(slot==21)novo--;else if(slot==23)novo++;else if(slot==24)novo+=10;
                    else if(slot==31)novo=limiteQuantidade(p,l);else return;
                }else{
                    long[] passos={1,100,1000,10000,100000};
                    if(slot>=11&&slot<=15)novo-=passos[slot-11];else if(slot>=20&&slot<=24)novo+=passos[slot-20];
                    else if(slot==31){p.closeInventory();msg(p,"Digite /loja preco "+referencia(s)+" "+referenciaProduto(s,m.produto)+" <valor>");return;}else return;
                }
                abrirAjuste(p,s,m.produto,m.page,m.compra,novo);
            }catch(IllegalArgumentException|ArithmeticException ex){if(Files.exists(pending))fault(ex);msg(p,ex.getMessage()==null?"Valor invalido.":ex.getMessage());}
            catch(Exception ex){fault(ex);msg(p,"Operacao interrompida. Contate ADM.");}
        });
    }
    private void abrirGerenciamento(Player p,Shop s) {
        require(s.owner.equals(p.getUniqueId()),"Apenas o dono pode configurar a loja.");
        GerenciarMenu m=new GerenciarMenu(s.id);
        m.inv=Bukkit.createInventory(m,27,"Configurar: "+s.name);
        m.inv.setItem(4,button(Material.PAPER,"§e"+s.name+" | Desconto: "+discount(s)+"%"));
        m.inv.setItem(10,button(Material.CHEST,"§aEditar precos dos produtos"));
        m.inv.setItem(11,button(Material.GOLD_INGOT,"§aFinancas"));
        m.inv.setItem(12,button(Material.BOOK,"§aHistorico"));
        m.inv.setItem(13,button(Material.NAME_TAG,"§aNome e aparencia"));
        m.inv.setItem(14,button(Material.BARREL,"§aAbastecimento por funil"));
        m.inv.setItem(15,button(Material.EMERALD,"§aVer produtos da loja"));
        m.inv.setItem(16,button(Material.PAPER,"§aComo retirar ou remover"));
        m.inv.setItem(19,button(Material.PAPER,"§eAplicar desconto de 0%"));
        m.inv.setItem(20,button(Material.PAPER,"§eAplicar desconto de 10%"));
        m.inv.setItem(21,button(Material.PAPER,"§eAplicar desconto de 25%"));
        m.inv.setItem(22,button(Material.PAPER,"§eAplicar desconto de 45%"));
        m.inv.setItem(23,button(Material.PAPER,"§eOutro desconto: digite o valor"));
        p.openInventory(m.inv);
    }
    private void gerenciarClique(InventoryClickEvent e,GerenciarMenu m) {
        e.setCancelled(true);
        if(frozen || !(e.getWhoClicked() instanceof Player p) || !p.hasPermission("desastrelojas.usar") || e.getClick()!=ClickType.LEFT) return;
        int slot=e.getRawSlot();
        if(slot<0 || slot>=27) return;
        if(!Set.of(10,11,12,13,14,15,16,19,20,21,22,23).contains(slot)) return;
        Bukkit.getScheduler().runTask(this,()->{
            if(!p.isOnline() || frozen || !p.hasPermission("desastrelojas.usar") || p.getOpenInventory().getTopInventory().getHolder()!=m) return;
            try {
                Shop s=shop(p,m.shop,true,false,false);
                String ref=referencia(s);
                p.closeInventory();
                switch(slot) {
                    case 10 -> {msg(p,"Para cadastrar itens novos, use perto do NPC: /loja estoque "+ref+" <preco>");shop(p,s.id,true,true,false);abrirPrecos(p,s,0);}
                    case 11 -> finance(p,s,false);
                    case 12 -> finance(p,s,true);
                    case 13 -> {msg(p,"Renomear: /loja nome "+ref+" <novo nome>");msg(p,"Aparencia: /loja aparencia "+ref+" <profissao>");}
                    case 14 -> {msg(p,"Olhe para seu barril e use /loja funil "+ref);msg(p,"Desligar: /loja desvincular "+ref);}
                    case 15 -> {shop(p,s.id,true,true,true);open(p,s,0);}
                    case 16 -> {msg(p,"Retirar perto do NPC: /loja retirar "+ref+" <produto> <quantidade>");msg(p,"Excluir loja vazia de qualquer lugar: /loja remover "+ref);}
                    case 19,20,21,22 -> {
                        int d=switch(slot){case 19 -> 0; case 20 -> 10; case 21 -> 25; default -> 45;};
                        p.performCommand("loja desconto "+s.id+" "+d);
                    }
                    case 23 -> msg(p,"Use /loja desconto "+ref+" <0-45>");
                }
            } catch(IllegalArgumentException ex) {msg(p,ex.getMessage());}
        });
    }
    private static final List<String> ACOES=List.of("ajuda","criar","lista","configurar","gerenciar","editar","ver","estoque","depositar","retirar","comprar","preco","desconto","nome","aparencia","financas","historico","funil","desvincular","remover");
    @Override public List<String> onTabComplete(CommandSender sender,Command command,String alias,String[] a){
        if(!(sender instanceof Player p)||!p.hasPermission("desastrelojas.usar"))return List.of();
        List<String> opcoes=new ArrayList<>();
        if(a.length==1)opcoes.addAll(ACOES);
        else if(a.length==2&&!Set.of("criar","ajuda","lista").contains(a[0].toLowerCase(Locale.ROOT))){
            boolean cliente=Set.of("ver","comprar").contains(a[0].toLowerCase(Locale.ROOT));
            for(Shop o:shops.values()){
                if(cliente){if(perto(p,o))opcoes.add(referenciaCliente(o));}
                else if(o.owner.equals(p.getUniqueId()))opcoes.add(referencia(o));
            }
        }else if(a.length==3&&Set.of("comprar","preco","retirar").contains(a[0].toLowerCase(Locale.ROOT))){
            try{boolean cliente=a[0].equalsIgnoreCase("comprar");Shop s=shop(p,resolverLoja(p,a[1],!cliente),!cliente,!a[0].equalsIgnoreCase("retirar"),!a[0].equalsIgnoreCase("preco"));
                for(int id:s.items.keySet())opcoes.add(referenciaProduto(s,id));
            }catch(IllegalArgumentException ignored){}
        }else if(a.length==4&&(a[0].equalsIgnoreCase("comprar")||a[0].equalsIgnoreCase("retirar")))opcoes.addAll(List.of("1","8","16","32","64"));
        else if(a.length==3&&a[0].equalsIgnoreCase("desconto"))opcoes.addAll(List.of("0","5","10","15","20","25","30","35","40","45"));
        else if(a.length==3&&a[0].equalsIgnoreCase("aparencia"))opcoes.addAll(List.of("fazendeiro","bibliotecario","ferreiro","armeiro","ferramenteiro","pescador","acougueiro","cartografo","pastor","clerigo","nenhuma"));
        String prefixo=apelido(a[a.length-1]);
        return opcoes.stream().distinct().filter(x->apelido(x).startsWith(prefixo)).sorted().toList();
    }
    private ItemStack button(Material m,String name){ItemStack i=new ItemStack(m);ItemMeta meta=i.getItemMeta();meta.setDisplayName(name);i.setItemMeta(meta);return i;}
    @Override public boolean onCommand(CommandSender sender,Command c,String alias,String[] a){
        if(!(sender instanceof Player p)){sender.sendMessage("Use no jogo.");return true;}if(!p.hasPermission("desastrelojas.usar"))return true;
        if(a.length==0||a[0].equalsIgnoreCase("ajuda")){msg(p,"/loja configurar <nome> | criar <nome> | lista | ver <nome> | depositar <nome> <preco> | retirar <nome> <produto> <qtd> | comprar <nome> [produto] [qtd] | preco <nome> [produto] [valor] | desconto <nome> <0-45> | nome <nome> <nome> | aparencia <nome> <profissao> | remover <nome> | estoque <nome> <preco> | financas <nome> | historico <nome> | funil <nome> | desvincular <nome>");return true;}
        if(frozen){msg(p,"Comercio suspenso para verificacao administrativa.");return true;}
        try{
            switch(a[0].toLowerCase(Locale.ROOT)){
                case "criar" -> {require(a.length>=2,"Informe o nome.");create(p,String.join(" ",Arrays.copyOfRange(a,1,a.length)));}
                case "lista" -> {for(Shop s:shops.values())if(s.owner.equals(p.getUniqueId()))msg(p,s.name+" | comando: "+referencia(s)+" | desconto "+discount(s)+"% | "+s.location.getBlockX()+", "+s.location.getBlockY()+", "+s.location.getBlockZ());}
                default -> {
                    require(a.length>=2,"Informe o nome da loja. Use TAB para completar.");String action=a[0].toLowerCase(Locale.ROOT);boolean customer=action.equals("ver")||action.equals("comprar");
                    Shop s=shop(p,resolverLoja(p,a[1],!customer),!customer,!Set.of("retirar","remover","financas","historico","desvincular","configurar","gerenciar","editar").contains(action),!GERENCIAMENTO_REMOTO.contains(action));
                    switch(action){
                        case "configurar", "gerenciar", "editar" -> abrirGerenciamento(p,s);
                        case "ver" -> open(p,s,0);
                        case "estoque" -> {require(a.length==3,"/loja estoque <nome> <preco>");openDeposit(p,s,price(a[2]));}
                        case "financas" -> finance(p,s,false);
                        case "historico" -> finance(p,s,true);
                        case "funil" -> bindFeeder(p,s);
                        case "desvincular" -> {s.feeder=null;save();msg(p,"Abastecimento desligado; itens no barril continuam nele. Para outro vinculo use barril novo.");}
                        case "depositar" -> {require(a.length==3,"/loja depositar <nome> <preco>");deposit(p,s,price(a[2]));}
                        case "retirar" -> {require(a.length==4,"/loja retirar <nome> <produto> <qtd>");withdraw(p,s,resolverProduto(s,a[2]),amount(a[3]));}
                        case "comprar" -> {require(a.length<=4,"/loja comprar <nome> [produto] [quantidade]");if(a.length==2)open(p,s,0);else{int id=resolverProduto(s,a[2]);if(a.length==3)abrirAjuste(p,s,id,0,true,1);else buy(p,s,id,amount(a[3]));}}
                        case "preco" -> {require(a.length<=4,"/loja preco <nome> [produto] [valor]");if(a.length==2)abrirPrecos(p,s,0);else{int id=resolverProduto(s,a[2]);if(a.length==3)abrirAjuste(p,s,id,0,false,listing(s,""+id).cents);else{alterarPreco(s,id,price(a[3]));msg(p,"Preco alterado.");}}}
                        case "desconto" -> {require(a.length==3,"/loja desconto <nome> <0-45>");int d=Integer.parseInt(a[2]);require(d>=0&&d<=Math.min(45,getConfig().getInt("desconto-maximo-percentual",45)),"Desconto fora do limite.");s.discount=d;s.day=today();save();msg(p,"Desconto de "+d+"% ate meia-noite. Sem sorteio.");}
                        case "nome" -> {require(a.length>=3,"Informe o nome.");String name=String.join(" ",Arrays.copyOfRange(a,2,a.length));require(name.length()<=32&&!name.isBlank()&&!name.contains("§"),"Nome invalido.");require(nomeDisponivel(p.getUniqueId(),name,s),"Voce ja tem uma loja com esse nome, ou o nome e invalido.");Villager v=localizarNpc(p,s);s.name=name;configure(v,s);save();msg(p,"Nome alterado.");}
                        case "aparencia" -> {require(a.length==3,"Use uma profissao: FARMER, LIBRARIAN, ARMORER, TOOLSMITH, NONE...");Villager.Profession profession=Villager.Profession.valueOf(switch(apelido(a[2])){case "fazendeiro","agricultor" -> "FARMER";case "bibliotecario" -> "LIBRARIAN";case "ferreiro","ferramenteiro" -> "TOOLSMITH";case "armeiro" -> "WEAPONSMITH";case "armaduras" -> "ARMORER";case "pescador" -> "FISHERMAN";case "acougueiro" -> "BUTCHER";case "cartografo" -> "CARTOGRAPHER";case "pastor" -> "SHEPHERD";case "clerigo" -> "CLERIC";case "nenhuma" -> "NONE";default -> a[2].toUpperCase(Locale.ROOT);});Villager v=localizarNpc(p,s);s.appearance=profession.name();configure(v,s);save();msg(p,"Aparencia alterada.");}
                        case "remover" -> {require(s.items.values().stream().allMatch(l->l.quantity==0),"Retire todo o estoque antes.");Villager v=localizarNpc(p,s);begin("REMOVER "+s.id+" dono="+s.owner);v.remove();shops.remove(s.id);finish();msg(p,"Loja removida, sem reembolso.");}
                        default -> msg(p,"Comando desconhecido. /loja ajuda");
                    }
                }
            }
        }catch(IllegalArgumentException|ArithmeticException e){if(Files.exists(pending))fault(e);msg(p,e.getMessage()==null?"Entrada invalida.":e.getMessage());}catch(Exception e){fault(e);msg(p,"Operacao interrompida. Contate ADM.");}return true;
    }
    private String id(Entity e){return e.getPersistentDataContainer().get(tag,PersistentDataType.STRING);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=false) public void interact(PlayerInteractEntityEvent e){String id=id(e.getRightClicked());if(id==null)return;e.setCancelled(true);if(e.getHand()!=EquipmentSlot.HAND)return;Player p=e.getPlayer();if(!p.hasPermission("desastrelojas.usar")||frozen)return;try{Shop s=shop(p,id,false,true);require(s.npc.equals(e.getRightClicked().getUniqueId()),"NPC invalido.");if(p.isSneaking()&&s.owner.equals(p.getUniqueId()))abrirGerenciamento(p,s);else open(p,s,0);}catch(IllegalArgumentException ex){msg(p,ex.getMessage());}}
    @EventHandler(priority=EventPriority.HIGHEST) public void click(InventoryClickEvent e){
        if(e.getView().getTopInventory().getHolder() instanceof PrecosMenu pm){cliquePrecos(e,pm);return;}
        if(e.getView().getTopInventory().getHolder() instanceof AjusteMenu am){cliqueAjuste(e,am);return;}
        if(e.getView().getTopInventory().getHolder() instanceof GerenciarMenu g){gerenciarClique(e,g);return;}
        if(e.getView().getTopInventory().getHolder() instanceof DepositMenu d){
            e.setCancelled(true);if(frozen||!(e.getWhoClicked() instanceof Player p)||!p.hasPermission("desastrelojas.usar"))return;
            if(e.getClickedInventory()!=p.getInventory()||e.getSlot()<0||e.getSlot()>=36||!(e.getClick()==ClickType.LEFT||e.getClick()==ClickType.SHIFT_LEFT))return;
            try{Shop s=shop(p,d.shop,true,true);depositSlot(p,s,d.cents,e.getSlot());}catch(IllegalArgumentException|ArithmeticException ex){if(Files.exists(pending))fault(ex);msg(p,ex.getMessage());}catch(Exception ex){fault(ex);msg(p,"Deposito interrompido. Contate ADM.");}return;
        }
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m))return;e.setCancelled(true);if(!(e.getWhoClicked() instanceof Player p)||!p.hasPermission("desastrelojas.usar")||frozen)return;int slot=e.getRawSlot();if(slot<0||slot>=54)return;try{Shop s=shop(p,m.shop,false,true);if(slot==45||slot==53){int next=m.page+(slot==45?-1:1);Bukkit.getScheduler().runTask(this,()->{if(p.isOnline()&&!frozen&&p.getOpenInventory().getTopInventory().getHolder()==m)open(p,s,next);});return;}if(!m.ids.containsKey(slot)||!(e.getClick()==ClickType.LEFT||e.getClick()==ClickType.SHIFT_LEFT))return;int id=m.ids.get(slot);Listing l=s.items.get(id);if(l==null)return;require(m.discount==discount(s)&&Objects.equals(m.basePrices.get(slot),l.cents)&&Objects.equals(m.shownPrices.get(slot),total(s,l,1)),"Preco mudou. Feche e reabra a loja.");long q=e.isShiftClick()?Math.min(l.quantity,l.item.getMaxStackSize()):1;require(q>0,"Sem estoque.");Bukkit.getScheduler().runTask(this,()->{if(!menuAtual(p,m))return;try{Shop atual=shop(p,m.shop,false,true);Listing item=listing(atual,""+id);require(item.item.isSimilar(l.item)&&item.cents==l.cents&&discount(atual)==m.discount,"Preco mudou. Reabra a loja.");abrirAjuste(p,atual,id,m.page,true,q);}catch(IllegalArgumentException|ArithmeticException ex){msg(p,ex.getMessage());}});}catch(IllegalArgumentException|ArithmeticException ex){if(Files.exists(pending))fault(ex);msg(p,ex.getMessage());}catch(Exception ex){fault(ex);msg(p,"Venda interrompida. Contate ADM.");}}
    @EventHandler public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Menu||e.getView().getTopInventory().getHolder() instanceof DepositMenu||e.getView().getTopInventory().getHolder() instanceof GerenciarMenu||e.getView().getTopInventory().getHolder() instanceof PrecosMenu||e.getView().getTopInventory().getHolder() instanceof AjusteMenu)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void damage(EntityDamageEvent e){if(id(e.getEntity())!=null)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void transform(EntityTransformEvent e){if(id(e.getEntity())!=null)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void teleport(EntityTeleportEvent e){if(id(e.getEntity())!=null)e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST) public void trade(InventoryOpenEvent e){if(e.getInventory() instanceof MerchantInventory m && m.getMerchant() instanceof Villager v && id(v)!=null)e.setCancelled(true);}
}
