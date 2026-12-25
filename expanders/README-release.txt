Archive expanders
=================

HyperZebra uses these two programs to expand classic Macintosh archives that
are dropped on it or opened in it. Each one also runs on its own with Java 17
or later:

  Peeler.jar   StuffIt (.sit, .sea), Compact Pro (.cpt), BinHex (.hqx) and
               MacBinary (.bin) files. A Java port of Peeler by pappadf
               (MIT License, LICENSE-Peeler.txt).
  jLHA.jar     LHA archives (.lzh, .lha), MacLHA's included. Built on jLHA
               by Michel Ishizuka (LICENSE-jLHA.txt).

Double-click a jar (or run "java -jar Peeler.jar" with no arguments) and
drop archives on its window: they are expanded beside themselves. From a
command line:

  java -jar Peeler.jar [-l] [-d folder] [--appledouble] archive...
  java -jar jLHA.jar   [-l] [-d folder] [--appledouble] archive...

  -l             list the contents instead of expanding
  -d folder      expand into this folder (default: beside the archive)
  --appledouble  write resource forks and Finder info as "._name" files
                 (the default on Windows and Linux; on macOS they are
                 written natively)

Password-protected archives are not supported.
