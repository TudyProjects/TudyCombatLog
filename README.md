# TudyCombatLog

Paper 26.4.1 için hafif, ActionBar ve BossBar destekli PvP savaş sayacı ve savaştan kaçma (combat log) koruması eklentisi.

## Öne Çıkan Özellikler

- Oyuncular birbirine vurduğunda varsayılan 15 saniyelik savaş sayacı başlar ve her vuruşta yenilenir
- Süre bitmeden oyundan çıkan oyuncu otomatik olarak ölür ve eşyaları yere düşer
- `messages.yml` üzerinden `ACTIONBAR`, `BOSSBAR`, `BOTH` (ikisi birden), `CHAT` ve `TITLE` desteği
- Savaş sırasında yasaklı komutları engelleme (`config.yml` üzerinden özelleştirilebilir)
- Asenkron GitHub UpdateChecker desteği

## Komutlar

| Komut | Türkçe Alias | Açıklama |
| :--- | :--- | :--- |
| `/tudycombatlog reload` | `—` | Yapılandırma ve mesaj dosyalarını yeniler |

## Yetkiler (Permissions)

| Yetki | Varsayılan | Açıklama |
| :--- | :---: | :--- |
| `tudycombatlog.admin` | `op` | Eklenti yapılandırmasını yenileme yetkisi |
| `tudycombatlog.bypass` | `false` | Savaş sayacından ve komut kısıtlamasından muafiyet |

## Kurulum

1. En güncel `TudyCombatLog-1.0.jar` dosyasını sunucunuzun `plugins/` klasörüne atın.
2. Sunucuyu başlatın; `plugins/TudyCombatLog/` altında `config.yml` ve `messages.yml` otomatik oluşturulur.

---
**Geliştirici:** `tudy314` · **Seri:** [TudyProjects](https://github.com/TudyProjects)
