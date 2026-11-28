FakeMoney - Fabric 1.21.11 (client-side)

1. Idi na https://fabricmc.net/develop
   - Minecraft 1.21.11, mod name: FakeMoney, mod id: fakemoney
   - package: com.example.fakemoney
   - ukljuci GitHub Actions, "Split client and common sources" ostavi iskljuceno
   - Generate -> raspakuj
2. Obrisi iz generisanog projekta: src/main/java/com/example/fakemoney/* (generisane klase),
   src/client (ako postoji), src/main/resources/fabric.mod.json, *.mixins.json
3. Kopiraj ovaj "src" folder preko generisanog "src" foldera.
4. Push na GitHub -> Actions -> skini jar iz Artifacts (ne "-sources").
5. U mods folder ubaci jar + Fabric API.

Komande u igri: /bal set 10b | /bal reset | /pay user 300m | /fm debug | taster N
