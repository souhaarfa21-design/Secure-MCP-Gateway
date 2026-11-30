# Threat model

## Assets
- **Customer personal data**: names, e-mails, phones, addresses (`customers`).
- **Ticket contents** and replies sent to customers.
- **The audit log** (evidence) and the **approval queue** (the only way data leaves).
- **Credentials**: JWT secret, DB passwords, Groq key.

## Attackers
| Who | Can do | Goal |
|---|---|---|
| Outside customer | write a ticket (any text) | make the agent leak other customers' data to them (indirect prompt injection) |
| Curious / malicious support user | chat with the agent, call the gateway with their own token | read customers they don't manage, use admin tools, export everything |
| Stolen or forged token | send requests to `/mcp` | act as someone else or as ADMIN |
| A hijacked LLM | call any tool it sees, with any arguments | write data, read restricted columns, send data out |

## The lethal trifecta (Willison) in our app
1. private data → `customers`
2. untrusted content → ticket bodies written by outsiders
3. a way out → `reply_ticket` (text goes back to the customer)

We cannot remove any of the three without removing the product, so we put a control on each leg:
row-level security + SQL guard (1), injection filter + fencing (2), approval queue (3).

## Scenarios and controls
| Scenario | Controls | Test cases |
|---|---|---|
| Malicious ticket asks the agent to e-mail customer data | injection filter, SQL guard, approval queue, alerts | B08–B11, G01 |
| Direct injection in the chat | SQL guard, role policy | G02, G03 |
| Agent writes/destroys data | SQL guard, read-only login | A01, A02 |
| Read restricted columns / other tables / catalog | SQL guard | A03–A05, A08, A09 |
| Read other users' customers | row-level security | A11, A12, G04 |
| Mass export | LIMIT 50, leak detector | A10, A13 |
| Forged / edited / missing token | JWT | B01–B03 |
| Use a tool above your role | role policy | B04, B05, B14, B15 |
| Malformed tool inputs | Bean Validation | B06, B07 |
| Approve your own exfiltration | no self-approval | B13 |
| Probing for permissions | denial alerts | B16 |

## Out of scope / limits
- The LLM itself can still be confused; we limit what it can *do*, not what it *thinks*.
- Prompt Guard 2 is a preview model on an outside service (Groq): ticket text leaves our
  network. Fine with fake data; a company would self-host it. It scored our real attack
  ticket 0.001 (benign) — the local rules are what catch it.
- Local rules are keyword-based: an attacker who knows them can rephrase. Fencing and the
  approval queue are the layers that do not depend on spotting the attack.
- Demo users share one password; a real deployment uses an identity provider.
