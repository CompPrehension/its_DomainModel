grammar LoqiGrammar;

fullTreeDecl: treeDeclHelpers* treeDecl treeDeclHelpers* EOF;

treeDeclHelpers: metaDecl
               | fragmentDef
               | lambdaDef
               ;

fullExp : exp EOF;

model : topDecl* EOF
      ;

topDecl : classDecl
        | enumDecl
        | objDecl
        | addMetaDecl
        | addClassDataDecl
        | varDecl
        ;

//Классы ----------

classDecl : CLASS id (':' id)? ('{' classMemberDecl* '}')? metadataSection? ;

addClassDataDecl : VALUES FOR CLASS id ('{' propertyValueStatement* '}')? ;

classMemberDecl : propertyDecl
                | propertyValueStatement
                | relationshipDecl
                ;

propertyDecl : (CLASS | OBJ) PROP id paramsDecl? ':' type metadataSection? ';'
             | (CLASS | OBJ) PROP id (':' type)? '=' value metadataSection? ';'
             ;

relationshipDecl : REL id paramsDecl? '(' idList ')' (':' relationshipKind)? metadataSection? ';' ;

relationshipKind : scaleType
                 | scaleType? relationshipQuantifier
                 | relationshipDependency
                 ;

relationshipQuantifier : '{' linkCount '->' linkCount '}'
                       ;
linkCount : INTEGER
          | '*'
          ;

scaleType : LINEAR
          | PARTIAL
          ;

relationshipDependency : relationshipDependencyType TO (id | relationshipRef);
relationshipDependencyType : (OPPOSITE | TRANSITIVE | BETWEEN | CLOSER | FURTHER ) ;

relationshipRef : id '->' id ;

propertyRef : id '.' id ;

//Енамы ---------

enumDecl : ENUM id ('{' enumMemberList? '}')? metadataSection? ;

enumMemberList : enumMemberDecl (',' enumMemberDecl)* ','? ;

enumMemberDecl : id metadataSection? ;

// Объекты ------

objDecl: varLeftPart? OBJ? id ':' id ('{' objStatement* '}')? metadataSection? ;

objStatement : propertyValueStatement
             | relationshipLinkStatement
             ;

dynamicObjStatement : dynamicPropertyValueStatement
             | dynamicRelationshipLinkStatement
             ;

propertyValueStatement : id paramsValues? '=' value ';' ;

relationshipLinkStatement : id paramsValues? '(' idList ')' ';' ;

dynamicPropertyValueStatement : id paramsValues? '=' exp ';' ;

dynamicRelationshipLinkStatement : id paramsValues? '(' exp (',' exp)* ','? ')' ';'
                                 | '(' exp ')' '?' id paramsValues? '(' exp (',' exp)* ','? ')' ';'
;

varDecl :  varLeftPart id;

varLeftPart : VAR idList '=' ;

// Метаданные ---------

addMetaDecl: META FOR metaRef metadataSection?;

metaRef : OBJ? id
        | CLASS id
        | propertyRef
        | relationshipRef
        | ENUM id
        | enumValueRef
        ;

metadataSection : '[' (metadataPropertyDecl (';' metadataPropertyDecl)* ';'?)? ']' ;

metadataPropertyDecl : (id '.')? id '=' value ;

// Прочее -----------------

paramsDecl : '<' (paramDecl (',' paramDecl)* ','?)? '>' ;

paramDecl : id ':' type ;

paramsValues : '<' value (',' value)* ','? '>' #orderedParamsValues
            | '<' (namedParamValue (',' namedParamValue)* ','?) ? '>' #namedParamsValues
            ;

namedParamValue : id '=' value ;

type : id       //ссылка на Enum
     | intType
     | doubleType
     | BOOL_TYPE
     | STRING_TYPE
     ;

intType : INT_TYPE intRange? ;
intRange : '[' intRangeStart ',' signedInteger? ']'
         | '{' intList '}'
         ;
intRangeStart : signedInteger? ; //костыль, чтобы в коде можно было отличить первую границу от второй
intList : signedInteger (',' signedInteger)* ','? ;

doubleType : DOUBLE_TYPE doubleRange? ;
doubleRange : '[' doubleRangeStart ',' signedDouble? ']'
         | '{' doubleList '}'
         ;
doubleRangeStart : signedDouble? ; //костыль, чтобы в коде можно было отличить первую границу от второй
doubleList : signedDouble (',' signedDouble)* ','? ;

//Меняя состав или порядок приоритета выражений не забудьте поменять OperatorLoqiWriter
operand
    : value                         #valueLiteral
    | ID                            #treeVar
    | CLASS':'ID                    #classLiteral
    | OBJ':'ID                      #objLiteral
    | '$'ID                         #variable
    | namespaceResolution '(' callArgs? ')' #callExpr
    | '(' exp ')'                   #parenthesisExp
    | operand '->' ID paramsValuesExpr?              #getByRelationship
    // Нежадный выбор оставляет '<' для сравнения в A.i < 5 and A.i > -1.
    | operand '.' ID paramsValuesExpr??              #getProperty
    | operand '.' CLASS '(' ')'                      #getClassExp
    | operand '=>' ID paramsValuesExpr? '(' relationshipObjectArgs ')' '.' ID  #getRelationshipParamExp
    | operand '=>' ID paramsValuesExpr? '(' relationshipObjectArgs? ')'        #checkRelationshipExp
    | NOT operand                       #notExp
    | operand (PLUS | MINUS) operand     #arithmeticExp
    | operand IS operand                 #isExp
    | FIND ID ID '{' exp '}'                    #findByConditionExp
    | FIND_EXTREME ID '[' exp ']' AMONG ID ID '{' exp '}'      #findExtremeExp
    | FOR_ANY ID ID ('[' exp ']')? '{' exp '}'                      #existQuantifierExp
    | FOR_ALL ID ID ('[' exp ']')? '{' exp '}'                    #forAllQuantifierExp
    | '+' OBJ ':' id '(' ('{' dynamicObjStatement* '}')? metadataSection? ')' #addNewObjectExp
    | IF '(' exp ')' exp (ELSE exp )?                  #ifExp
    | '{' ( exp (';' exp)* ';'? )? '}'                 #blockExp
    ;

// Сравнения не образуют цепочек: A.p<1> - 1 допускает только вычитание.
// Внутри параметра '>' в первую очередь закрывает список аргументов.
exp
    : operand ((GREATER|LESS|GTE|LTE) operand)??    #compareExp
    | exp '.' COMPARE '(' exp ')'   #threewayCompareExp
    | exp (EQ|NOT_EQ) exp           #equalityExp
    | exp AS exp                   #castExp
    | exp AND exp                   #andExp
    | exp OR exp                    #orExp
    | <assoc=right>  exp '?' exp ':' exp                    #ternaryIfExp
    | exp '+=>' ID paramsValuesExpr? '(' (exp ',')* exp ')'    #addRelationshipExp
    | exp '-=>' ID paramsValuesExpr? '(' (exp ',')* exp ')'    #removeRelationshipExp
    | <assoc=right> exp '=' exp                             #assignExp
    ;

paramsValuesExpr : '<' (namedParamValueExpr (',' namedParamValueExpr)* ','?) ? '>' #namedParamsValuesExpr
            |'<' exp (',' exp)* ','? '>' #orderedParamsValuesExpr
            ;

relationshipObjectArgs : exp (',' exp)* ','? ;

namedParamValueExpr : ID '=' exp ;

signedInteger : MINUS? INTEGER ;
signedDouble : MINUS? DOUBLE ;

value : signedInteger
      | signedDouble
      | BOOLEAN
      | STRING
      | enumValueRef
      ;

enumValueRef : id ':' id ;

idList : id (',' id)* ','? ;

id : ID ;

//-------------ОПИСАНИЕ ДЕРЕВА-----------

treeDecl : THOUGHT_PROCESS_GRAPH id '(' treeVarDecls? ')' thoughtBranch metadataSection?
         ;

thoughtBranch : '{' stmts '}';

treeVarDecls : treeVarDecl (',' treeVarDecl)* ','?;

treeVarDecl: id ':' type '=' exp
           | id ':' type
           ;

typedVar: id ':' type;

typedVarLinear: type id;

stmts : stmt (';' stmt)* ';'? ;

stmt: concludeBranchResult
    | whileCycle (AS id)?
    | branchAggregation (AS id)?
    | cycleAggregation (AS id)?
    | findAction (AS id)?
    | question (AS id)?
    | callStmt metadataSection?
    | mergeStmt
    ;

mergeStmt: MERGE;

whileCycle: WHILE '(' exp ')' aggBranches;

expBranches: branches
           | out exp ELSE thoughtBranch // thoughtBranch is outcome, only for booleans
           ;

aggBranches: branches
           | thoughtBranch out outcomeType // thoughtBranch is agg body
           ;

callRedirBranches: branches
                 | out outcomeTypeList
                 ;

branchAggregation: AGG aggregation aggBranches ;

cycleAggregation: CYCLE aggregation '(' exp ')' findErrorCategories? WITH typedVarLinear aggBranches ;

findAction: VAR typedVar (WITH '(' treeVarDecls ')')? findErrorCategories? '=' exp expBranches?
           ;

findErrorCategories: ERROR '(' findErrorCategory (',' findErrorCategory)* ','? ')';

findErrorCategory: INTEGER ':' type (AS id)? arrow exp;

question: ASK '(' exp ')' expBranches
        | ASK SWITCH '(' exp ')' expBranches
        | ASK '(' exp ')' WITH TRIVIAL '[' exp ']' expBranches
        | ASK TUPLE '(' tupleQuestionPart (';' tupleQuestionPart)* ';'? ')' '{' tupleBranch* '}'
        ;

tupleQuestionPart: exp (WITH '[' tupleQuestionOutcomeList ']')? (AS id)?;

tupleQuestionOutcomeList: tupleQuestionOutcome (',' tupleQuestionOutcome)* ','?;

tupleQuestionOutcome: tupleQuestionOutcomeValue (AS id)?;

tupleQuestionOutcomeValue: value
                      | CLASS ':' id
                      | OBJ ':' id
                      | CORRECT
                      | ERROR
                      | NULL
                      ;

tuple: '(' exp (';' exp)* ';'? ')';

tupleBranch: tuple arrow thoughtBranch;

// `fragment` - ключевое слово (объявление фрагмента), но в вызове `fragment:name(...)` это пространство имен
namespaceResolution: (ID | FRAGMENT) (':' ID)*
                   ;

callArgs: exp (',' exp)* ','? ;

callStmt: namespaceResolution '(' callArgs? ')' callRedirBranches?
        ;

branches: '{' branch* '}';

arrow: '->'
     | '-[' ID ']->'
     ;

out: OUT
   | OUT '[' ID ']'
   ;

branch: outcomeTypeList arrow thoughtBranch ';'?
      | outcomeTypeList arrow OUT ';'
      | expList arrow thoughtBranch ';'?
      | expList arrow OUT ';'
      ;

outcomeTypeList: outcomeType (',' outcomeType)* ','?
               ;

expList: exp (',' exp)* ','?
       ;

outcomeType: CORRECT
           | ERROR
           | BOOLEAN
           | NULL
           ;

aggregation: AND
           | OR
           | MUTEX
           | HYP
           ;

concludeBranchResult: CONCLUDE ':' outcomeType (WITH '(' exp ')')? (metadataSection | AS id)?
                    | CONCLUDE ':' callStmt (WITH '(' exp ')')? (metadataSection | AS id)?
                    ;

metaDecl: META FOR id metadataSection;


fragmentDef: FRAGMENT id '(' treeVarDecls? ')' thoughtBranch;

lambdaDef: LAMBDA id '(' treeVarDecls? ')' '=' exp ';';

//-------------ЛЕКСЕР---------------

//Литералы

INTEGER : DECIMAL ;

DECIMAL : ( '0' | [1-9] Digit* ) ;

DOUBLE : (Digit* '.' Digit+) ExponentPart?
       | Digit+ ExponentPart
       | DECIMAL [dD]
       ;

BOOLEAN : TRUE
        | FALSE
        ;

STRING : '"""' (~[\\] | EscapeSequence)*? '"""'
       | '\'\'\'' (~[\\] | EscapeSequence)*? '\'\'\''
       | '"' (~["\\\r\n] | EscapeSequence)* '"'
       | '\'' (~['\\\r\n] | EscapeSequence)* '\''
       ;

// Ключевые слова

FIND  : 'find';
FIND_EXTREME : 'findExtreme' ;
IS   :   'is';
AS : 'as' ;
AND     :  'and';
OR   : 'or';
NOT  : 'not';
COMPARE : 'compare';
FOR_ANY  : 'forAny';
FOR_ALL : 'forAll';
AMONG    : 'among';
IF : 'if' ;
ELSE : 'else' ;
WITH : 'with' ;

CLASS : 'class' ;
OBJ : 'obj' ;
ENUM : 'enum' ;
PROP : 'prop' ;
REL : 'rel' ;
THOUGHT_PROCESS_GRAPH: 'tpg' ;

VALUES : 'values' ;
META : 'meta' ;

FOR : 'for' ;
TO : 'to' ;

LINEAR : 'linear' ;
PARTIAL : 'partial' ;

OPPOSITE : 'opposite' ;
TRANSITIVE : 'transitive' ;
BETWEEN : 'between' ;
CLOSER : 'closer' ;
FURTHER : 'further' ;

VAR : 'var' ;
WHILE : 'while' ;
CYCLE : 'cycle' ;
AGG : 'agg';
ASK : 'ask';
SWITCH : 'switch' ;
TRIVIAL: 'trivial' ;
TUPLE: 'tuple';

INT_TYPE : 'int' ;
DOUBLE_TYPE : 'double' ;
BOOL_TYPE : 'bool' ;
STRING_TYPE : 'string' ;

TRUE : 'true' ;
FALSE : 'false' ;
NULL : 'null' ;

HYP: 'hyp' ;
MUTEX: 'mutex' ;

OUT: 'out';
FRAGMENT: 'fragment';
LAMBDA: 'lambda';
MERGE: 'merge';

CONCLUDE : 'conclude';
CORRECT : 'correct' ;
ERROR : 'error' ;

EQ : '==' ;
PLUS : '+' ;
MINUS : '-' ;
NOT_EQ : '!=' ;
GREATER : '>' ;
LESS : '<' ;
GTE : '>=' ;
LTE : '<=';

//Идентификаторы

ID : Letter LetterOrDigit*      //См. LoqiStringUtils#isSimpleName
   | '`' NonWhiteSpace+ '`'     //Экранированный идентификатор позволяет что угодно, кроме пробелов
   ;

// Whitespace and comments

WS:                 WhiteSpace+      -> channel(HIDDEN);
COMMENT:            '/*' .*? '*/'    -> channel(HIDDEN);
LINE_COMMENT:       '//' ~[\r\n]*    -> channel(HIDDEN);

// Fragments

fragment WhiteSpace : [ \t\r\n\u000C] ;
fragment NonWhiteSpace : ~[ \t\r\n\u000C] ;

fragment EscapeSequence
    : '\\' [btnfr"'\\]
//    | '\\' 'u005c'? ([0-3]? [0-7])? [0-7]
//    | '\\' 'u'+ HexDigit HexDigit HexDigit HexDigit
    ;

fragment LetterOrDigit
    : Letter
    | Digit
    ;

fragment Letter
    : [a-zA-Z_]
    ;

fragment Digit
    : [0-9]
    ;

fragment HexDigit
    : [0-9a-fA-F]
    ;

fragment ExponentPart
    : [eE] [+-]? Digit+
    ;
